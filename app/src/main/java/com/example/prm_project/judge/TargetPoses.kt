package com.example.prm_project.judge

import com.example.prm_project.model.Bone
import com.example.prm_project.model.Joint
import com.example.prm_project.model.TargetPose

/** 모든 목표 자세의 허용 오차(°). 첫 통합 데모(#36) 뒤에 조정할 값이다. */
const val TARGET_POSE_TOLERANCE_DEG = 15f

/**
 * 처음 제시할 목표 자세 목록. #73의 운동 하나가 자세 하나다. 측정 방법과 값은 `documents/target-poses.md`에 있다.
 *
 * - 각도는 손으로 계산한 임시값이다. #25 머지 후 실측 중앙값으로 교체한다.
 * - [TargetPose.targetAngles]에는 그 자세를 정의하는 관절만 넣는다. 일치율은 넣은 관절의 평균이라,
 *   관절을 모두 넣으면 다른 자세와 구분이 흐려진다. 키는 [JOINT_ANGLES]의 키만 쓴다.
 * - 뼈 방향은 거울 화면 기준이다. 정면이면 실제 왼쪽 팔다리가 화면 오른쪽(0° 쪽)에 있다.
 * - 다리가 앞뒤로 움직이는 자세는 실제 왼쪽을 카메라로 향해 옆으로 선다. 그러면 앞쪽이 화면 왼쪽(180°)이고,
 *   먼 쪽 관절은 가려져 잘 안 잡히므로 왼쪽 관절만 판정한다.
 * - id는 기록과 판정 결과가 참조하므로 바꾸거나 지우지 않는다. 새 자세는 뒤에 추가한다.
 */
val TARGET_POSES: List<TargetPose> = listOf(
    pose(
        "squat", "스쿼트", -125f, arms(180f, 180f, 180f, 180f) + legs(160f, 60f, 160f, 60f),
        Joint.LEFT_SHOULDER to 125f, Joint.LEFT_HIP to 75f, Joint.LEFT_KNEE to 80f,
    ),
    pose(
        "lunge", "앞굽이", -90f, arms(60f, 165f, 60f, 165f) + legs(80f, -10f, 180f, 90f),
        Joint.LEFT_HIP to 170f, Joint.LEFT_KNEE to 90f,
    ),
    pose(
        "jumping_jack", "팔벌려뛰기", -90f, arms(-60f, -60f, -120f, -120f) + legs(65f, 65f, 115f, 115f),
        Joint.LEFT_SHOULDER to 150f, Joint.RIGHT_SHOULDER to 150f, Joint.LEFT_HIP to 155f, Joint.RIGHT_HIP to 155f,
    ),
    pose(
        "high_knee", "무릎 들기", -90f, arms(60f, 150f, 135f, -135f) + legs(180f, 90f, 90f, 90f),
        Joint.LEFT_SHOULDER to 30f, Joint.LEFT_HIP to 90f, Joint.LEFT_KNEE to 90f,
    ),
)

/** 팔 뼈 방향(°). */
private fun arms(leftUpper: Float, leftFore: Float, rightUpper: Float, rightFore: Float) = mapOf(
    Bone.LEFT_UPPER_ARM to leftUpper, Bone.LEFT_FOREARM to leftFore,
    Bone.RIGHT_UPPER_ARM to rightUpper, Bone.RIGHT_FOREARM to rightFore,
)

/** 다리 뼈 방향(°). */
private fun legs(leftThigh: Float, leftShin: Float, rightThigh: Float, rightShin: Float) = mapOf(
    Bone.LEFT_THIGH to leftThigh, Bone.LEFT_SHIN to leftShin,
    Bone.RIGHT_THIGH to rightThigh, Bone.RIGHT_SHIN to rightShin,
)

/** [torso]는 몸통·목 방향(°)이다. 판정에 안 쓰는 뼈도 채워 가이드에 몸 전체가 보이게 한다. */
private fun pose(id: String, name: String, torso: Float, limbs: Map<Bone, Float>, vararg angles: Pair<Joint, Float>) =
    TargetPose(
        id, name, mapOf(*angles), TARGET_POSE_TOLERANCE_DEG,
        boneDirections = mapOf(Bone.TORSO to torso, Bone.NECK to torso) + limbs,
    )
