package com.example.prm_project.online

import com.example.prm_project.battle.MatchConnection
import com.example.prm_project.battle.OpponentPose
import com.example.prm_project.battle.PlayerSnapshot
import com.example.prm_project.battle.Progress
import com.example.prm_project.battle.RoomSnapshot
import com.example.prm_project.battle.RoomStatus
import com.example.prm_project.battle.SharedPose
import com.google.android.gms.tasks.Task
import com.google.firebase.database.ChildEventListener
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import java.util.logging.Level
import java.util.logging.Logger
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Firebase Realtime Database의 방 하나(`rooms/{key}`)와의 연결. 방 만들기나 입장에 성공한 뒤에 [open]으로 리스너를 붙인다.
 *
 * `.info/connected`가 true가 될 때마다 onDisconnect(`connected=false`)를 먼저 등록하고 그다음 `connected=true`를 쓴다.
 * onDisconnect는 한 번 실행되면 사라지므로 다시 연결될 때마다 등록한다. 입장용 쓰기는 반복하지 않는다.
 *
 * @param initial 방 만들기·입장 때 알고 있는 방 값. 리스너의 첫 값이 오기 전까지 쓴다.
 */
class FirebaseMatchConnection(
    private val db: FirebaseDatabase,
    private val key: String,
    override val myUid: String,
    override val isHost: Boolean,
    initial: RoomSnapshot,
) : MatchConnection {
    private val roomRef = db.getReference(ROOMS).child(key)
    private val connectedRef = roomRef.child(PLAYERS).child(myUid).child(CONNECTED)
    private val infoRef = db.getReference(".info/connected")

    private val _room = MutableStateFlow<RoomSnapshot?>(initial)
    override val room: StateFlow<RoomSnapshot?> = _room.asStateFlow()
    private val _serverConnected = MutableStateFlow(false)
    override val serverConnected: StateFlow<Boolean> = _serverConnected.asStateFlow()

    private var presenceOn = false
    private var removeRoomOnDisconnect = isHost && initial.status == RoomStatus.WAITING
    private var roomOn = false

    // 자세는 초당 여러 번 바뀌므로 방과 다른 경로에 둔다. 방 리스너가 자세마다 다시 불리지 않게 하려는 것이다.
    private val posesRef = db.getReference(POSES).child(key)
    private val myPoseRef = posesRef.child(myUid)
    private val _opponentPose = MutableStateFlow<OpponentPose>(OpponentPose.Waiting)
    override val opponentPose: StateFlow<OpponentPose> = _opponentPose.asStateFlow()
    private var poseSequence = 0
    private var poseTick = 0
    private var posesOn = false

    private val posesListener = object : ChildEventListener {
        override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) = onOpponentPose(snapshot)
        override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) = onOpponentPose(snapshot)

        // 상대가 끝내고 자세를 지워도 마지막 자세를 남긴다. 화면이 오래된 자세를 흐리게 그린다.
        override fun onChildRemoved(snapshot: DataSnapshot) = Unit
        override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) = Unit

        override fun onCancelled(error: DatabaseError) {
            logger.log(Level.WARNING, "Pose listener cancelled: ${error.message}")
        }
    }

    private val roomListener = object : ValueEventListener {
        override fun onDataChange(snapshot: DataSnapshot) {
            _room.value = parseRoom(snapshot)
        }

        override fun onCancelled(error: DatabaseError) {
            logger.log(Level.WARNING, "Room listener cancelled: ${error.message}")
        }
    }

    private val presenceListener = object : ValueEventListener {
        override fun onDataChange(snapshot: DataSnapshot) {
            val connected = snapshot.getValue(Boolean::class.java) == true
            if (connected && presenceOn) {
                // 대기 중인 방장이 강제 종료되면 서버가 방을 지운다. 시작 직전에 취소한다.
                if (removeRoomOnDisconnect) roomRef.onDisconnect().removeValue()
                myPoseRef.onDisconnect().removeValue()
                connectedRef.onDisconnect().setValue(false).addOnSuccessListener {
                    if (presenceOn) connectedRef.setValue(true)
                }
            }
            _serverConnected.value = connected
        }

        override fun onCancelled(error: DatabaseError) = Unit
    }

    /** 방 리스너와 연결 상태 리스너를 붙인다. */
    fun open() {
        if (!roomOn) {
            roomOn = true
            roomRef.addValueEventListener(roomListener)
        }
        if (!presenceOn) {
            presenceOn = true
            infoRef.addValueEventListener(presenceListener)
        }
        if (!posesOn) {
            posesOn = true
            posesRef.addChildEventListener(posesListener)
        }
    }

    override fun sendPose(pose: SharedPose?) {
        poseTick = (poseTick + 1) % 100
        myPoseRef.setValue(pose?.encode(poseTick) ?: SharedPose.NOT_SHARED)
    }

    private fun onOpponentPose(snapshot: DataSnapshot) {
        if (snapshot.key == myUid) return
        val text = snapshot.getValue(String::class.java) ?: return
        if (text == SharedPose.NOT_SHARED) {
            _opponentPose.value = OpponentPose.NotShared
            return
        }
        val pose = SharedPose.decode(text) ?: return
        _opponentPose.value = OpponentPose.Shown(pose, ++poseSequence)
    }

    override suspend fun sendReady() = roomRef.child(PLAYERS).child(myUid).child("ready").setValue(true).succeeded()

    /**
     * 방 삭제 예약을 취소하고 시작한다. 취소는 하위 경로의 예약까지 지우므로 connected=false 예약을 다시 등록한다.
     */
    override suspend fun startPlaying(): Boolean {
        removeRoomOnDisconnect = false
        if (!roomRef.onDisconnect().cancel().succeeded()) return false
        if (!connectedRef.onDisconnect().setValue(false).succeeded()) return false
        return roomRef.child(STATUS).setValue(PLAYING).succeeded()
    }

    override suspend fun sendProgress(progress: Progress) =
        roomRef.child(PLAYERS).child(myUid).updateChildren(progress.toMap()).succeeded()

    override suspend fun finishRun(progress: Progress) =
        roomRef.child(PLAYERS).child(myUid).updateChildren(progress.toMap() + (FINISHED to true)).succeeded()

    override suspend fun closeMatch() = roomRef.child(STATUS).setValue(FINISHED_STATUS).succeeded()

    override suspend fun claimOpponentDropped(progress: Progress): Boolean {
        val me = "$PLAYERS/$myUid"
        val update = progress.toMap().mapKeys { "$me/${it.key}" } + mapOf("$me/$FINISHED" to true, STATUS to FINISHED_STATUS)
        return roomRef.updateChildren(update).succeeded()
    }

    override suspend fun leave(forfeit: Boolean) {
        stopPresence()
        val current = _room.value ?: return
        when {
            current.status == RoomStatus.WAITING && isHost -> {
                connectedRef.onDisconnect().cancel()
                db.reference.updateChildren(mapOf("$ROOMS/$key" to null, "$SECRETS/$key" to null)).succeeded()
            }
            current.status == RoomStatus.PLAYING && forfeit ->
                roomRef.updateChildren(mapOf("$PLAYERS/$myUid/$CONNECTED" to false, STATUS to FINISHED_STATUS)).succeeded()
            current.status != RoomStatus.FINISHED -> connectedRef.setValue(false).succeeded()
        }
    }

    override fun close() {
        stopPresence()
        if (posesOn) {
            posesOn = false
            posesRef.removeEventListener(posesListener)
            myPoseRef.removeValue()
        }
        if (roomOn) {
            roomOn = false
            roomRef.removeEventListener(roomListener)
        }
    }

    private fun stopPresence() {
        if (!presenceOn) return
        presenceOn = false
        infoRef.removeEventListener(presenceListener)
    }

    private fun Progress.toMap(): Map<String, Any> = mapOf("score" to score, "combo" to combo, "beatIndex" to beatIndex)

    companion object {
        const val ROOMS = "rooms"
        const val SECRETS = "roomSecrets"
        const val POSES = "poses"
        const val PLAYERS = "players"
        const val STATUS = "status"
        const val CHART = "chart"
        const val CONNECTED = "connected"
        const val FINISHED = "finished"
        const val WAITING = "waiting"
        const val PLAYING = "playing"
        const val FINISHED_STATUS = "finished"

        private val logger = Logger.getLogger("FirebaseMatchConnection")

        /** 방 값을 읽는다. 방이 없거나 방장이 없으면 null. */
        fun parseRoom(snapshot: DataSnapshot): RoomSnapshot? {
            if (!snapshot.exists()) return null
            val host = snapshot.child("hostUid").getValue(String::class.java) ?: return null
            val status = when (snapshot.child(STATUS).getValue(String::class.java)) {
                PLAYING -> RoomStatus.PLAYING
                FINISHED_STATUS -> RoomStatus.FINISHED
                else -> RoomStatus.WAITING
            }
            val players = snapshot.child(PLAYERS).children.mapNotNull { player ->
                val uid = player.key ?: return@mapNotNull null
                uid to PlayerSnapshot(
                    ready = player.bool("ready"),
                    connected = player.bool(CONNECTED),
                    finished = player.bool(FINISHED),
                    score = player.int("score"),
                    combo = player.int("combo"),
                    beatIndex = player.int("beatIndex"),
                )
            }.toMap()
            val guest = snapshot.child("guestUid").getValue(String::class.java)
            return RoomSnapshot(host, guest, status, players, snapshot.child(CHART).getValue(String::class.java))
        }

        /** 새 참가자의 초기 값. 연결 표시는 onDisconnect를 등록한 뒤에 true로 바꾼다. */
        fun newPlayer(): Map<String, Any> =
            mapOf("ready" to false, CONNECTED to false, FINISHED to false, "score" to 0, "combo" to 0, "beatIndex" to 0)

        private fun DataSnapshot.bool(name: String) = child(name).getValue(Boolean::class.java) == true
        // 추후 개선: 현재 점수·콤보는 클라이언트가 정하고 규칙은 ">= 0"만 검사한다. 상대가 1e300 같은 값을 쓰면 Long 변환 예외로 이 리스너에서 앱이 죽을 수 있다.
        //   계획: 여기서는 runCatching 으로 읽어 범위 밖 값은 무시하고, 규칙에 상한(점수 <= 채보 박 수 × 만점)을 둔다.
        private fun DataSnapshot.int(name: String) = child(name).getValue(Long::class.java)?.toInt() ?: 0
    }
}

/** 작업이 끝날 때까지 기다린다. 실패하면 예외를 던진다. 완료 콜백은 메인 스레드에서 온다. */
internal suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    addOnCompleteListener { task ->
        val error = task.exception
        if (task.isSuccessful) cont.resume(task.result) else cont.resumeWithException(error ?: IllegalStateException("Task failed"))
    }
}

/** 쓰기가 서버에서 받아들여졌으면 true, 거부되거나 실패했으면 false. */
internal suspend fun Task<Void>.succeeded(): Boolean = try {
    await()
    true
} catch (error: Exception) {
    if (error is kotlin.coroutines.cancellation.CancellationException) throw error
    false
}
