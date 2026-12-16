package com.example.prm_project.online

import com.example.prm_project.routine.Routine
import com.example.prm_project.routine.RoutineCodes
import com.example.prm_project.routine.RoutineShare
import com.example.prm_project.routine.SHARE_LIMIT
import com.example.prm_project.routine.ShareError
import com.example.prm_project.routine.ShareResult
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
 * 루틴·채보 코드는 한 입력창(코드로 가져오기)에서 함께 받으므로, 새 코드가 다른 쪽([node])에 이미 있으면 쓰지 않는다.
 */
internal suspend fun FirebaseDatabase.codeTaken(node: String, code: String): Boolean = getReference(node).child(code).get().await().exists()

/** 한도를 다 써서 더 올릴 수 없다. */
internal class ShareLimitReached : Exception()

/**
 * [path]에 공유 한 건을 쓰면서 내 공유 수(`limits/{uid}/shares`)를 같은 요청에서 1 올린다.
 * 보안 규칙은 둘이 함께일 때만 받아 주므로, 코드가 겹쳐 거부되면 수도 오르지 않는다.
 */
// 추후 개선: 현재 규칙은 "같은 요청에서 shares 가 +1"만 보므로, 앱을 거치지 않고 한 요청에 공유 여러 건을 넣으면 1건으로 세어진다. 익명 계정을 새로 만들면 한도도 새로 생긴다.
//   계획: limits/{uid}/lastCode 에 이번 코드를 함께 쓰고 규칙이 lastCode === $code 를 확인해 요청당 1건으로 묶는다. 계정 남발은 App Check 와 운영자 알림(정기 점검)으로 막는다.
internal suspend fun FirebaseDatabase.writeShare(uid: String, path: String, value: Map<String, Any>): Boolean {
    val counter = "limits/$uid/shares"
    val count = getReference(counter).get().await().getValue(Long::class.java) ?: 0L
    if (count >= SHARE_LIMIT) throw ShareLimitReached()
    return reference.updateChildren(mapOf(path to value, counter to count + 1)).succeeded()
}

/**
 * `routines/{코드}`에 루틴을 올리고 받는다. 코드는 한 번 쓰면 바뀌지 않는다(보안 규칙이 덮어쓰기를 막는다).
 * 코드가 이미 쓰이고 있으면 새 코드로 몇 번 더 시도한다.
 */
class FirebaseRoutineShare(
    private val auth: FirebaseAuth = FirebaseAuth.getInstance(),
    private val db: FirebaseDatabase = FirebaseDatabase.getInstance(),
) : RoutineShare {

    override suspend fun upload(routine: Routine): ShareResult<String> = call {
        val uid = auth.currentUser?.uid ?: timed { checkNotNull(auth.signInAnonymously().await().user).uid }
        repeat(ATTEMPTS) {
            val code = RoutineCodes.new()
            if (timed { db.codeTaken(CHARTS_NODE, code) }) return@repeat
            val value = mapOf(
                NAME to Routine.cleanName(routine.name),
                CHARTS to routine.chartIds.joinToString(","),
                "owner" to uid,
                "createdAt" to ServerValue.TIMESTAMP,
            )
            if (timed { db.writeShare(uid, "$ROUTINES/$code", value) }) return@call ShareResult.Done(code)
        }
        ShareResult.Failed(ShareError.UNKNOWN)
    }

    override suspend fun download(code: String): ShareResult<Routine> = call {
        val normalized = RoutineCodes.normalize(code)
        if (!RoutineCodes.isValid(normalized)) return@call ShareResult.Failed(ShareError.INVALID_CODE)
        if (auth.currentUser == null) timed { auth.signInAnonymously().await() }
        val snapshot = timed { db.getReference(ROUTINES).child(normalized).get().await() }
        val charts = Routine.parseSharedCharts(snapshot.child(CHARTS).getValue(String::class.java).orEmpty())
        if (!snapshot.exists() || charts.isEmpty()) return@call ShareResult.Failed(ShareError.NOT_FOUND)
        val name = Routine.cleanName(snapshot.child(NAME).getValue(String::class.java).orEmpty()).ifBlank { "받은 루틴" }
        ShareResult.Done(Routine(id = "", name = name, chartIds = charts, shareCode = normalized))
    }

    /** 제한 시간을 넘기면 대기열에 남은 쓰기를 지우고 인터넷 오류로 본다. */
    private suspend fun <T> timed(block: suspend () -> T): T = try {
        withTimeout(TIMEOUT_MS) { block() }
    } catch (error: TimeoutCancellationException) {
        db.purgeOutstandingWrites()
        throw NetworkFailure(error)
    }

    private inline fun <T> call(block: () -> ShareResult<T>): ShareResult<T> = try {
        block()
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        logger.log(Level.WARNING, "Routine share failed", error)
        val network = error is NetworkFailure || error is FirebaseNetworkException || error.cause is FirebaseNetworkException
        ShareResult.Failed(
            when {
                error is ShareLimitReached -> ShareError.LIMIT
                network -> ShareError.NETWORK
                else -> ShareError.UNKNOWN
            },
        )
    }

    private class NetworkFailure(cause: Throwable) : Exception(cause)

    private companion object {
        const val ROUTINES = "routines"
        const val CHARTS_NODE = "charts"
        const val NAME = "name"
        const val CHARTS = "charts"
        const val ATTEMPTS = 3
        const val TIMEOUT_MS = 10_000L
        val logger: Logger = Logger.getLogger("FirebaseRoutineShare")
    }
}
