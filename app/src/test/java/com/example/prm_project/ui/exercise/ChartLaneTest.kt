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
    @Test fun `교대 반복과 연속 자세는 롱노트 블록 하나로 묶이고 휴식은 분리된다`() {
        val segs = groupSegments(listOf(ChartItem.Pose("squat", 1), ChartItem.Pose("stand", 1), ChartItem.Pose("squat", 1), ChartItem.Pose("stand", 1), ChartItem.Rest(2), ChartItem.Pose("t_pose", 1), ChartItem.Pose("t_pose", 2)))
        assertEquals(listOf(0 to 4, 4 to 6, 6 to 9), segs.map { it.startBeat to it.endBeat })
        assertTrue(segs[1].isRest && segs[0].poses == listOf("squat", "stand", "squat", "stand") && segs[2].poses.size == 3)
    }
}
