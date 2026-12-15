package com.example.prm_project.online

import com.example.prm_project.battle.LobbyError
import com.example.prm_project.battle.LobbyResult
import com.example.prm_project.battle.MatchLobby
import com.example.prm_project.battle.PlayerSnapshot
import com.example.prm_project.battle.RoomNames
import com.example.prm_project.battle.RoomSnapshot
import com.example.prm_project.battle.RoomStatus
import com.example.prm_project.online.FirebaseMatchConnection.Companion.PLAYERS
import com.example.prm_project.online.FirebaseMatchConnection.Companion.ROOMS
import com.example.prm_project.online.FirebaseMatchConnection.Companion.SECRETS
import com.example.prm_project.online.FirebaseMatchConnection.Companion.STATUS
import com.example.prm_project.online.FirebaseMatchConnection.Companion.WAITING
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import java.util.logging.Level
import java.util.logging.Logger
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

/**
 * Firebase 익명 로그인과 방 만들기·입장. 방 전체를 setValue로 쓰면 규칙에 거부되므로 여러 경로를 updateChildren으로 한 번에 쓴다.
 *
 * 연결이 끊긴 동안의 쓰기는 대기열에 남아 나중에 적용될 수 있다. 제한 시간을 넘기면 대기열을 비우고 인터넷 오류로 안내한다.
 */
class FirebaseLobby(
    private val auth: FirebaseAuth = FirebaseAuth.getInstance(),
    private val db: FirebaseDatabase = FirebaseDatabase.getInstance(),
) : MatchLobby {

    override suspend fun createRoom(name: String, password: String): LobbyResult = lobbyCall {
        validate(name, password)?.let { return@lobbyCall LobbyResult.Failed(it) }
        val uid = signIn()
        val key = RoomNames.roomKey(name)
        if (!writeNewRoom(uid, key, password)) {
            // 이름이 쓰이고 있다. 만든 지 오래된 방이면 규칙이 삭제를 허용하므로 지우고 한 번만 다시 만든다.
            val existing = FirebaseMatchConnection.parseRoom(timed { db.getReference(ROOMS).child(key).get().await() })
                ?: return@lobbyCall LobbyResult.Failed(LobbyError.UNKNOWN)
            if (existing.hostUid == uid && existing.status == RoomStatus.WAITING) deleteRoom(key)
            else if (!deleteRoom(key)) return@lobbyCall LobbyResult.Failed(LobbyError.NAME_TAKEN)
            if (!writeNewRoom(uid, key, password)) return@lobbyCall LobbyResult.Failed(LobbyError.NAME_TAKEN)
        }
        val initial = RoomSnapshot(uid, null, RoomStatus.WAITING, mapOf(uid to PlayerSnapshot()))
        LobbyResult.Joined(FirebaseMatchConnection(db, key, uid, isHost = true, initial).also { it.open() })
    }

    override suspend fun joinRoom(name: String, password: String): LobbyResult = lobbyCall {
        validate(name, password)?.let { return@lobbyCall LobbyResult.Failed(it) }
        val uid = signIn()
        val key = RoomNames.roomKey(name)
        val roomRef = db.getReference(ROOMS).child(key)
        val before = FirebaseMatchConnection.parseRoom(timed { roomRef.get().await() })
        RoomNames.joinError(before, uid)?.let { return@lobbyCall LobbyResult.Failed(it) }
        val update = mapOf(
            "$ROOMS/$key/guestUid" to uid,
            "$ROOMS/$key/$PLAYERS/$uid" to FirebaseMatchConnection.newPlayer(),
            "$SECRETS/$key/joins/$uid" to RoomNames.passwordHash(key, password),
        )
        if (!timed { db.reference.updateChildren(update).succeeded() }) {
            // 읽은 뒤에 상태가 바뀌었을 수 있으니 다시 읽어 확인하고, 그래도 문제가 없으면 비밀번호가 틀린 것이다.
            val after = FirebaseMatchConnection.parseRoom(timed { roomRef.get().await() })
            return@lobbyCall LobbyResult.Failed(RoomNames.joinError(after, uid) ?: LobbyError.WRONG_PASSWORD)
        }
        val initial = checkNotNull(before).copy(guestUid = uid, players = before.players + (uid to PlayerSnapshot()))
        LobbyResult.Joined(FirebaseMatchConnection(db, key, uid, isHost = false, initial).also { it.open() })
    }

    private suspend fun writeNewRoom(uid: String, key: String, password: String): Boolean {
        val room = "$ROOMS/$key"
        val update = mapOf(
            "$room/hostUid" to uid,
            "$room/$STATUS" to WAITING,
            "$room/createdAt" to ServerValue.TIMESTAMP,
            "$room/$PLAYERS/$uid" to FirebaseMatchConnection.newPlayer(),
            "$SECRETS/$key/hash" to RoomNames.passwordHash(key, password),
        )
        return timed { db.reference.updateChildren(update).succeeded() }
    }

    private suspend fun deleteRoom(key: String): Boolean =
        timed { db.reference.updateChildren(mapOf("$ROOMS/$key" to null, "$SECRETS/$key" to null)).succeeded() }

    private suspend fun signIn(): String {
        auth.currentUser?.uid?.let { return it }
        return try {
            timed { checkNotNull(auth.signInAnonymously().await().user).uid }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            throw if (error is FirebaseNetworkException || error is LobbyFailure) LobbyFailure(LobbyError.NETWORK)
            else LobbyFailure(LobbyError.SIGN_IN_FAILED, error)
        }
    }

    private fun validate(name: String, password: String): LobbyError? = when {
        !RoomNames.isValidName(name) -> LobbyError.INVALID_NAME
        !RoomNames.isValidPassword(password) -> LobbyError.INVALID_PASSWORD
        else -> null
    }

    /** 제한 시간 안에 끝나지 않으면 대기열에 남은 쓰기를 지우고 인터넷 오류로 본다. */
    private suspend fun <T> timed(block: suspend () -> T): T = try {
        withTimeout(TIMEOUT_MS) { block() }
    } catch (error: TimeoutCancellationException) {
        db.purgeOutstandingWrites()
        throw LobbyFailure(LobbyError.NETWORK, error)
    }

    private inline fun lobbyCall(block: () -> LobbyResult): LobbyResult = try {
        block()
    } catch (failure: LobbyFailure) {
        failure.cause?.let { logger.log(Level.WARNING, "Lobby failed: ${failure.error}", it) }
        LobbyResult.Failed(failure.error)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        logger.log(Level.WARNING, "Lobby failed", error)
        LobbyResult.Failed(if (error is FirebaseNetworkException) LobbyError.NETWORK else LobbyError.UNKNOWN)
    }

    private class LobbyFailure(val error: LobbyError, cause: Throwable? = null) : Exception(cause)

    private companion object {
        const val TIMEOUT_MS = 10_000L
        val logger: Logger = Logger.getLogger("FirebaseLobby")
    }
}
