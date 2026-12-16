package com.example.prm_project.online

import com.example.prm_project.chartgen.UserChart
import com.example.prm_project.chartgen.UserChartCodec
import com.example.prm_project.routine.ChartShare
import com.example.prm_project.routine.RoutineCodes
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
import org.json.JSONObject

/**
 * `charts/{코드}`에 내 채보를 올리고 받는다. [FirebaseRoutineShare]와 같은 방식이다(코드 6자, 덮어쓰기 금지).
 * 올리는 것은 [UserChartCodec.encode] 한 줄(자세 각도·뼈 방향·박자·이름)뿐이고 영상·관절 좌표는 없다.
 */
class FirebaseChartShare(
    private val auth: FirebaseAuth = FirebaseAuth.getInstance(),
    private val db: FirebaseDatabase = FirebaseDatabase.getInstance(),
) : ChartShare {
    override suspend fun upload(chart: UserChart): ShareResult<String> = call {
        val data = UserChartCodec.encode(chart).toString()
        if (data.length > UserChartCodec.MAX_JSON) return@call ShareResult.Failed(ShareError.UNKNOWN)
        val uid = auth.currentUser?.uid ?: timed { checkNotNull(auth.signInAnonymously().await().user).uid }
        repeat(ATTEMPTS) {
            val code = RoutineCodes.new()
            if (timed { db.codeTaken(ROUTINES, code) }) return@repeat
            val value = mapOf(NAME to chart.name, DATA to data, "owner" to uid, "createdAt" to ServerValue.TIMESTAMP)
            if (timed { db.writeShare(uid, "$CHARTS/$code", value) }) return@call ShareResult.Done(code)
        }
        ShareResult.Failed(ShareError.UNKNOWN)
    }

    /** 코드의 채보를 받는다. 이 기기에서 쓸 새 id를 붙인다. 형식이 어긋나면 없는 코드로 본다. */
    override suspend fun download(code: String): ShareResult<UserChart> = call {
        val normalized = RoutineCodes.normalize(code)
        if (!RoutineCodes.isValid(normalized)) return@call ShareResult.Failed(ShareError.INVALID_CODE)
        if (auth.currentUser == null) timed { auth.signInAnonymously().await() }
        val snapshot = timed { db.getReference(CHARTS).child(normalized).get().await() }
        val chart = snapshot.child(DATA).getValue(String::class.java)
            ?.let { runCatching { JSONObject(it) }.getOrNull() }
            ?.let { UserChartCodec.decode(UserChartCodec.newId(), it, normalized) }
            ?: return@call ShareResult.Failed(ShareError.NOT_FOUND)
        ShareResult.Done(chart)
    }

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
        logger.log(Level.WARNING, "Chart share failed", error)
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
        const val CHARTS = "charts"
        const val ROUTINES = "routines"
        const val NAME = "name"
        const val DATA = "data"
        const val ATTEMPTS = 3
        const val TIMEOUT_MS = 10_000L
        val logger: Logger = Logger.getLogger("FirebaseChartShare")
    }
}
