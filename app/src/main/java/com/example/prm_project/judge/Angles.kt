package com.example.prm_project.judge

import com.example.prm_project.model.Joint
import com.example.prm_project.model.Landmark
import com.example.prm_project.model.PoseFrame
import kotlin.math.acos
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * 판정에 쓰는 관절 각도 목록.
 *
 * 키는 각도의 꼭짓점 관절이고, 값은 꼭짓점에서 뻗는 양 끝 관절이다.
 * 키는 [com.example.prm_project.model.TargetPose.targetAngles]의 키와 같다.
 */
val JOINT_ANGLES: Map<Joint, Pair<Joint, Joint>> = mapOf(
    Joint.LEFT_ELBOW to (Joint.LEFT_SHOULDER to Joint.LEFT_WRIST),
    Joint.RIGHT_ELBOW to (Joint.RIGHT_SHOULDER to Joint.RIGHT_WRIST),
    Joint.LEFT_SHOULDER to (Joint.LEFT_HIP to Joint.LEFT_ELBOW),
    Joint.RIGHT_SHOULDER to (Joint.RIGHT_HIP to Joint.RIGHT_ELBOW),
    Joint.LEFT_HIP to (Joint.LEFT_SHOULDER to Joint.LEFT_KNEE),
    Joint.RIGHT_HIP to (Joint.RIGHT_SHOULDER to Joint.RIGHT_KNEE),
    Joint.LEFT_KNEE to (Joint.LEFT_HIP to Joint.LEFT_ANKLE),
    Joint.RIGHT_KNEE to (Joint.RIGHT_HIP to Joint.RIGHT_ANKLE),
)

/**
 * 세 관절이 이루는 각도를 잰다. [b]가 꼭짓점이다.
 *
 * 정규화 좌표의 x에 [width], y에 [height]를 곱해 픽셀 좌표로 바꾼 뒤 계산한다.
 * 비정사각 이미지에서 정규화 좌표로 바로 재면 각도가 틀리기 때문이다.
 *
 * @return 0~180°. [a]나 [c]가 [b]와 같은 위치라 벡터 길이가 0이면 [Float.NaN]이다.
 */
fun angle(a: Landmark, b: Landmark, c: Landmark, width: Int, height: Int): Float {
    val ax = ((a.x - b.x) * width).toDouble()
    val ay = ((a.y - b.y) * height).toDouble()
    val cx = ((c.x - b.x) * width).toDouble()
    val cy = ((c.y - b.y) * height).toDouble()

    val lengthA = sqrt(ax * ax + ay * ay)
    val lengthC = sqrt(cx * cx + cy * cy)
    if (lengthA == 0.0 || lengthC == 0.0) return Float.NaN

    val cos = ((ax * cx + ay * cy) / (lengthA * lengthC)).coerceIn(-1.0, 1.0)
    return Math.toDegrees(acos(cos)).toFloat()
}

/**
 * 각도를 이루는 뼈가 화면에서 같은 쪽 몸통(어깨~골반)의 이 비율보다 짧으면 그 각도는 재지 않는다.
 * 카메라 쪽을 향해 짧아진 뼈(예: 정면에서 앞으로 내민 위팔)는 점 몇 픽셀 흔들림에 방향이 뒤집혀 각도가 튀기 때문이다.
 * 실제 영상 3개에서 정상 각도의 뼈는 몸통의 0.31배 이상, 튀던 뼈는 0.2배 미만이었다.
 */
const val MIN_BONE_TO_TORSO = 0.2f

private fun distPx(p: Landmark, q: Landmark, width: Int, height: Int): Float =
    hypot((p.x - q.x) * width, (p.y - q.y) * height)

/** [vertex]와 같은 쪽 어깨~골반 길이(픽셀). 어깨나 골반이 없으면 null이다. */
private fun torsoPx(frame: PoseFrame, vertex: Joint): Float? {
    val side = vertex.name.substringBefore('_')
    val shoulder = frame.landmarks[Joint.valueOf("${side}_SHOULDER")] ?: return null
    val hip = frame.landmarks[Joint.valueOf("${side}_HIP")] ?: return null
    return distPx(shoulder, hip, frame.imageWidth, frame.imageHeight)
}

/**
 * [frame]에서 잴 수 있는 [JOINT_ANGLES]의 각도를 모두 잰다.
 *
 * 세 관절 중 하나라도 잡히지 않았거나, 뼈가 [MIN_BONE_TO_TORSO]보다 짧게 보이거나, 각도가 [Float.NaN]이면
 * 그 항목은 결과에 없다. 결과에 없는 각도는 판정에서 가려진 관절과 같이 다룬다(점수에서 빼고 틀린 관절로 치지 않는다).
 * 몸통을 잴 수 없으면 뼈 길이로 거르지 않는다.
 */
fun angles(frame: PoseFrame): Map<Joint, Float> {
    val result = mutableMapOf<Joint, Float>()
    for ((vertex, ends) in JOINT_ANGLES) {
        val a = frame.landmarks[ends.first] ?: continue
        val b = frame.landmarks[vertex] ?: continue
        val c = frame.landmarks[ends.second] ?: continue
        val torso = torsoPx(frame, vertex)
        val shortest = minOf(distPx(a, b, frame.imageWidth, frame.imageHeight), distPx(c, b, frame.imageWidth, frame.imageHeight))
        if (torso != null && shortest < MIN_BONE_TO_TORSO * torso) continue
        val degrees = angle(a, b, c, frame.imageWidth, frame.imageHeight)
        if (!degrees.isNaN()) result[vertex] = degrees
    }
    return result
}
