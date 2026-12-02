package com.example.prm_project.model

import androidx.annotation.DrawableRes

/**
 * 따라 해야 할 목표 자세.
 *
 * @property id 영어 문자열. 기록과 판정 결과가 참조하므로 한번 정하면 바꾸지 않는다.
 * @property targetAngles 키는 각도의 꼭짓점 관절, 값은 목표 각도(0~180°)다.
 * @property toleranceDeg 허용 오차(°)
 * @property chartImageRes 채보 그림. 없으면 null이다.
 * @property boneDirections 가이드 스켈레톤을 그릴 뼈 방향(°). 기준은 [Bone]과 같다(화면·거울 기준, 0° = 오른쪽,
 *   90° = 아래). 판정에는 쓰지 않는다. 빠진 뼈와 그 아래 관절은 가이드에 그리지 않으며, [Bone.TORSO]가 없으면 팔도 그리지 않는다.
 */
data class TargetPose(
    val id: String,
    val name: String,
    val targetAngles: Map<Joint, Float>,
    val toleranceDeg: Float,
    @DrawableRes val chartImageRes: Int? = null,
    val boneDirections: Map<Bone, Float> = emptyMap(),
)
