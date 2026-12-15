package com.example.prm_project.pose

import com.example.prm_project.model.Joint
import com.example.prm_project.model.Landmark

/**
 * 화면 표시용 발목. 카메라에 발목이 안 잡히거나 믿을 만하지 않을 때 뼈대가 무릎에서 끊겨 보이지 않게 한다.
 * 실제로 확인된 점이 아니므로 판정·각도 계산에는 쓰지 않고 [com.example.prm_project.model.PoseFrame.estimated]로만 넘긴다.
 *
 * 1. MediaPipe가 신뢰도는 낮게 줬어도 발목 위치를 냈으면 그 점을 쓴다. 녹화로 보니 굽힌 다리에서도 대개 실제 발목에 맞았다.
 * 2. 그 점도 없으면 엉덩이→무릎 방향 그대로 무릎에서 허벅지 길이 × [SHIN_TO_THIGH]만큼 간 점([of])을 쓴다.
 *    굽힌 다리에서는 틀리므로 마지막 수단이다. 계산이 1차식이라 정규화 좌표·픽셀 좌표 어디서나 같은 점이 나온다.
 */
internal object AnkleEstimate {
    /** 정강이 길이 / 허벅지 길이. 사람마다 0.9~1.1 정도다. */
    const val SHIN_TO_THIGH = 1.0f

    private val LEGS = listOf(
        Triple(Joint.LEFT_HIP, Joint.LEFT_KNEE, Joint.LEFT_ANKLE),
        Triple(Joint.RIGHT_HIP, Joint.RIGHT_KNEE, Joint.RIGHT_ANKLE),
    )

    fun of(hipX: Float, hipY: Float, kneeX: Float, kneeY: Float): Pair<Float, Float> =
        (kneeX + (kneeX - hipX) * SHIN_TO_THIGH) to (kneeY + (kneeY - hipY) * SHIN_TO_THIGH)

    /**
     * [landmarks](앱이 믿는 관절)에 엉덩이·무릎은 있는데 발목이 없는 다리의 표시용 발목.
     *
     * @param observed 신뢰도·화면 범위로 거르기 전 MediaPipe 관절(같은 좌표계). 발목이 있으면 그 점을 쓴다.
     */
    fun missing(landmarks: Map<Joint, Landmark>, observed: Map<Joint, Landmark> = emptyMap()): Map<Joint, Landmark> =
        LEGS.mapNotNull { (hip, knee, ankle) ->
            if (ankle in landmarks) return@mapNotNull null
            val h = landmarks[hip] ?: return@mapNotNull null
            val k = landmarks[knee] ?: return@mapNotNull null
            observed[ankle]?.let { return@mapNotNull ankle to it }
            if (k.y <= h.y) return@mapNotNull null // 무릎이 엉덩이보다 위면(잘못 잡혔거나 다리를 든 자세) 직선 추정은 위로 가므로 그리지 않는다
            val (x, y) = of(h.x, h.y, k.x, k.y)
            ankle to Landmark(x, y, likelihood = 0f)
        }.toMap()
}
