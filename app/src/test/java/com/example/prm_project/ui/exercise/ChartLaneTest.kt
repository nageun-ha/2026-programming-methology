package com.example.prm_project.ui.exercise

import com.example.prm_project.model.Bone
import com.example.prm_project.model.ChartItem
import org.junit.Assert.*
import org.junit.Test

class ChartLaneTest {
    @Test fun `판정 시각에는 채보가 판정선에 있다`() = assertEquals(0f, displayOffset(3, 6, nowBeats = 3f))
    @Test fun `아직 안 온 항목은 남은 박자만큼 오른쪽에 있다`() = assertEquals(2f, displayOffset(3, 6, nowBeats = 1f))
    @Test fun `다음 항목이 오기 전까지 앞 동작은 판정 칸에 머문다`() = assertEquals(0f, displayOffset(0, 3, nowBeats = 2.5f))
    @Test fun `다음 항목이 도착하면 앞 동작은 사라진다`() = assertNull(displayOffset(0, 3, nowBeats = 3f))
    @Test fun `다음 항목 진입 구간에서 앞 카드 투명도가 줄어든다`() = assertEquals(0.4f, cardAlpha(3, 2.6f, isLast = false), 1e-4f)
    @Test fun `왼팔 들기는 거울 기준 왼팔이 위를 향한다`() = assertEquals(-90f, defaultBones("left_arm_up")[Bone.LEFT_UPPER_ARM])
    @Test fun `2동작과 3동작 반복은 롱노트로 묶이고 대각선 대기열에 다음 동작을 순서대로 담는다`() {
        val s2 = groupSegments(List(2) { listOf(ChartItem.Pose("squat", 1), ChartItem.Pose("stand", 1)) }.flatten()).single()
        val s3 = groupSegments(List(2) { listOf(ChartItem.Pose("a", 1), ChartItem.Pose("b", 1), ChartItem.Pose("c", 1)) }.flatten()).single()
        assertTrue(nextPoseQueue(s2.poses, 0) == listOf("stand") && nextPoseQueue(s3.poses, 0) == listOf("b", "c") && nextPoseQueue(s3.poses, 1) == listOf("c", "a"))
    }
}
