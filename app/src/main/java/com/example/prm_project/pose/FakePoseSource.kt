package com.example.prm_project.pose

import android.os.SystemClock
import com.example.prm_project.model.DetectionState
import com.example.prm_project.model.EdgeWarning
import com.example.prm_project.model.Joint
import com.example.prm_project.model.Landmark
import com.example.prm_project.model.PoseFrame
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.yield

/**
 * 카메라·포즈 라이브러리 없이 판정(②)과 화면(③)을 개발하기 위한 가짜 [PoseSource].
 *
 * [fps]로 아래 5.3초 시나리오를 끝없이 반복한다. 좌표는 [PoseFrame] 규칙(0~1, 거울 기준)을 따르므로
 * 사용자 오른쪽 관절이 화면 오른쪽(x > 0.5)에 있다.
 *
 * | 구간(초) | 자세 | 감지 상태 |
 * |---|---|---|
 * | 0~2 | 서 있기 | DETECTED |
 * | 2~4 | 오른손 들기 | DETECTED |
 * | 4~4.3 | 오른손 들기 좌표 유지 | SOFTWARE_LOSS |
 * | 4.3~5.3 | 화면 밖 (모든 관절 [PoseFrame.outOfFrame], 오른쪽 [PoseFrame.edge] = 1) | USER_CAUSED_LOSS |
 *
 * 수집 쪽이 한 프레임 간격보다 늦으면 실제 카메라처럼 밀린 프레임을 건너뛴다.
 * [frames]는 cold flow라 수집할 때마다 시나리오 처음부터 시작한다.
 * [PoseFrame.timestampMs]는 실제 카메라와 같은 [SystemClock.elapsedRealtime] 기준이다. 테스트는 [clock]을 바꿔 넣는다.
 */
class FakePoseSource(
    private val fps: Int = 30,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
) : PoseSource {

    init {
        require(fps > 0) { "fps must be positive: $fps" }
    }

    override val frames: Flow<PoseFrame> = flow {
        val startMs = clock()
        var index = 0L
        while (true) {
            index = maxOf(index, (clock() - startMs) * fps / 1000) // 늦었으면 놓친 프레임은 건너뛴다
            emit(frameAt(index * 1000 / fps, startMs))
            index++
            val waitMs = startMs + index * 1000 / fps - clock() // 목표 시각까지 남은 시간만 기다려 늦어짐이 쌓이지 않는다
            if (waitMs > 0) delay(waitMs) else yield() // delay(0 이하)는 양보하지 않으므로, 밀렸어도 한 번은 차례를 넘긴다
        }
    }

    /** 시나리오 시작 후 [elapsedMs]일 때의 프레임. */
    internal fun frameAt(elapsedMs: Long, startMs: Long = 0): PoseFrame {
        val timestampMs = startMs + elapsedMs
        return when (elapsedMs % CYCLE_MS) {
            in 0L until 2000L -> frame(STANDING, timestampMs, DetectionState.DETECTED)
            in 2000L until 4000L -> frame(RIGHT_HAND_UP, timestampMs, DetectionState.DETECTED)
            in 4000L until 4300L -> frame(RIGHT_HAND_UP, timestampMs, DetectionState.SOFTWARE_LOSS)
            else -> frame(
                emptyMap(), timestampMs, DetectionState.USER_CAUSED_LOSS,
                outOfFrame = Joint.entries.toSet(), edge = EdgeWarning(0f, 1f, 0f, 0f), // 오른쪽으로 나감
            )
        }
    }

    private fun frame(
        landmarks: Map<Joint, Landmark>,
        timestampMs: Long,
        detection: DetectionState,
        outOfFrame: Set<Joint> = emptySet(),
        edge: EdgeWarning = EdgeWarning.NONE,
    ) = PoseFrame(landmarks, IMAGE_WIDTH, IMAGE_HEIGHT, timestampMs, detection, outOfFrame, edge = edge)

    private companion object {
        const val CYCLE_MS = 5300L
        const val IMAGE_WIDTH = 480
        const val IMAGE_HEIGHT = 640

        fun lm(x: Float, y: Float) = Landmark(x, y, likelihood = 0.99f)

        val STANDING = mapOf(
            Joint.NOSE to lm(0.50f, 0.20f),
            Joint.LEFT_SHOULDER to lm(0.40f, 0.30f), Joint.RIGHT_SHOULDER to lm(0.60f, 0.30f),
            Joint.LEFT_ELBOW to lm(0.38f, 0.42f), Joint.RIGHT_ELBOW to lm(0.62f, 0.42f),
            Joint.LEFT_WRIST to lm(0.37f, 0.53f), Joint.RIGHT_WRIST to lm(0.63f, 0.53f),
            Joint.LEFT_HIP to lm(0.45f, 0.55f), Joint.RIGHT_HIP to lm(0.55f, 0.55f),
            Joint.LEFT_KNEE to lm(0.45f, 0.72f), Joint.RIGHT_KNEE to lm(0.55f, 0.72f),
            Joint.LEFT_ANKLE to lm(0.45f, 0.88f), Joint.RIGHT_ANKLE to lm(0.55f, 0.88f),
        )

        val RIGHT_HAND_UP = STANDING + mapOf(
            Joint.RIGHT_ELBOW to lm(0.64f, 0.20f),
            Joint.RIGHT_WRIST to lm(0.66f, 0.10f),
        )
    }
}
