package com.example.prm_project.ui.exercise

import com.example.prm_project.model.Bone
import com.example.prm_project.model.ChartItem
import com.example.prm_project.model.ExercisePhase
import com.example.prm_project.model.ExerciseState
import kotlin.math.cos
import org.junit.Assert.*
import org.junit.Test

class ChartLaneTest {
    @Test
    fun `판정 시각에는 채보가 판정선에 있다`() = assertEquals(0f, displayOffset(3, 6, nowBeats = 3f))

    @Test
    fun `아직 안 온 항목은 남은 박자만큼 오른쪽에 있다`() = assertEquals(2f, displayOffset(3, 6, nowBeats = 1f))

    @Test
    fun `다음 항목이 오기 전까지 앞 동작은 판정 칸에 머문다`() = assertEquals(0f, displayOffset(0, 3, nowBeats = 2.5f))

    @Test
    fun `다음 항목이 도착하면 앞 동작은 사라진다`() = assertNull(displayOffset(0, 3, nowBeats = 3f))

    @Test
    fun `다음 항목 진입 구간에서 앞 카드 투명도가 줄어든다`() =
        assertEquals(0.4f, cardAlpha(3, 2.6f, isLast = false), 1e-4f)

    @Test
    fun `거울 기준 왼쪽 팔다리는 화면 왼쪽으로 뻗고 옆모습은 화면 오른쪽을 본다`() {
        val jj = defaultBones("jumping_jack")
        val squat = defaultBones("squat")
        assertTrue(cos(Math.toRadians(jj.getValue(Bone.LEFT_UPPER_ARM).toDouble())) < 0.0)
        assertTrue(cos(Math.toRadians(jj.getValue(Bone.RIGHT_UPPER_ARM).toDouble())) > 0.0)
        assertTrue(cos(Math.toRadians(squat.getValue(Bone.TORSO).toDouble())) > 0.0)
    }

    @Test
    fun `2동작과 3동작 반복은 롱노트로 묶이고 대각선 대기열에 다음 동작을 순서대로 담는다`() {
        val twoPose = List(2) { listOf(ChartItem.Pose("squat", 1), ChartItem.Pose("stand", 1)) }.flatten()
        val threePose = List(2) {
            listOf(ChartItem.Pose("a", 1), ChartItem.Pose("b", 1), ChartItem.Pose("c", 1))
        }.flatten()
        val s2 = groupSegments(twoPose).single()
        val s3 = groupSegments(threePose).single()
        assertEquals(listOf("stand"), nextPoseQueue(s2.poses, 0))
        assertEquals(listOf("b", "c"), nextPoseQueue(s3.poses, 0))
        assertEquals(listOf("c", "a"), nextPoseQueue(s3.poses, 1))
    }

    /** 이어진 휴식 항목을 하나의 구간으로 계산한다. */
    @Test
    fun `휴식 구간에서만 현재 휴식 박자와 남은 박자 수를 계산한다`() {
        val items = listOf(ChartItem.Pose("squat", 3), ChartItem.Rest(2), ChartItem.Rest(1), ChartItem.Pose("lunge", 2))
        val playing = ExerciseState.INITIAL.copy(phase = ExercisePhase.PLAYING, startedAtMs = 1L, beatIndex = 2)
        val restFirst = ExerciseState.INITIAL.copy(phase = ExercisePhase.REST, startedAtMs = 1L, beatIndex = 3)
        val restLast = ExerciseState.INITIAL.copy(phase = ExercisePhase.REST, startedAtMs = 1L, beatIndex = 5)
        assertNull(restStatus(items, playing))
        assertEquals(RestStatus(elapsedBeats = 0, totalBeats = 3), restStatus(items, restFirst))
        assertEquals(3, restStatus(items, restFirst)?.remainingBeats)
        assertEquals(RestStatus(elapsedBeats = 2, totalBeats = 3), restStatus(items, restLast))
        assertEquals(1, restStatus(items, restLast)?.remainingBeats)
    }

    /** 표시 점보다 긴 휴식의 마지막 박자에서도 진행이 완전히 찬다. */
    @Test
    fun `8박자보다 긴 휴식은 점 8개를 비율대로 채우고 마지막 박자에 모두 찬다`() {
        assertEquals(1, RestStatus(elapsedBeats = 0, totalBeats = 16).filledDots(8))
        assertEquals(4, RestStatus(elapsedBeats = 7, totalBeats = 16).filledDots(8))
        assertEquals(8, RestStatus(elapsedBeats = 15, totalBeats = 16).filledDots(8))
        assertEquals(2, RestStatus(elapsedBeats = 1, totalBeats = 3).filledDots(3))
    }
}
