package com.example.prm_project.battle

import com.example.prm_project.judge.DEMO_CHART
import com.example.prm_project.model.ChartItem
import com.example.prm_project.model.Grade
import com.example.prm_project.model.JudgeResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class BattleScoreTest {
    private var nextBeat = 0

    private fun BattleScore.judge(grade: Grade, failed: Boolean = false, beat: Int = nextBeat++) =
        apply(JudgeResult("squat", grade, recognitionFailed = failed, beatIndex = beat, elapsedMs = 0L))

    @Test
    fun `콤보 4까지는 보너스가 없고 5번째 성공부터 1점씩 더한다`() {
        val score = BattleScore()
        repeat(4) { score.judge(Grade.PERFECT) }
        assertEquals(12, score.score)
        assertEquals(4, score.combo)

        score.judge(Grade.PERFECT)
        assertEquals(5, score.combo)
        assertEquals(16, score.score)

        score.judge(Grade.GREAT)
        assertEquals(6, score.combo)
        assertEquals(19, score.score)
    }

    @Test
    fun `BAD는 1점이고 콤보를 0으로 만든다`() {
        val score = BattleScore()
        repeat(5) { score.judge(Grade.GREAT) }
        assertEquals(11, score.score)

        score.judge(Grade.BAD)
        assertEquals(0, score.combo)
        assertEquals(12, score.score)

        repeat(4) { score.judge(Grade.PERFECT) }
        assertEquals(4, score.combo)
        assertEquals(24, score.score)
    }

    @Test
    fun `인식 실패는 등급이 GREAT여도 0점이고 콤보를 0으로 만든다`() {
        val score = BattleScore()
        repeat(4) { score.judge(Grade.PERFECT) }
        score.judge(Grade.GREAT, failed = true)
        assertEquals(12, score.score)
        assertEquals(0, score.combo)
        assertEquals(1, score.recognitionFailCount)

        score.judge(Grade.PERFECT)
        assertEquals(1, score.combo)
        assertEquals(15, score.score)
    }

    @Test
    fun `MISS는 0점이고 콤보를 0으로 만든다`() {
        val score = BattleScore()
        repeat(3) { score.judge(Grade.PERFECT) }
        score.judge(Grade.MISS)
        assertEquals(9, score.score)
        assertEquals(0, score.combo)
    }

    @Test
    fun `같은 박자 번호의 판정은 한 번만 센다`() {
        val score = BattleScore()
        score.judge(Grade.PERFECT, beat = 3)
        assertFalse(score.judge(Grade.PERFECT, beat = 3))
        assertFalse(score.judge(Grade.MISS, beat = 3))
        assertEquals(3, score.score)
        assertEquals(1, score.combo)
        assertEquals(1, score.judgedCount)
    }

    @Test
    fun `데모 채보 30번을 모두 PERFECT로 하면 116점`() {
        val poseBeats = DEMO_CHART.items.flatMap { item -> List(item.beats) { item is ChartItem.Pose } }
            .withIndex().filter { it.value }.map { it.index }
        assertEquals(30, poseBeats.size)

        val score = BattleScore()
        poseBeats.forEach { score.judge(Grade.PERFECT, beat = it) }
        assertEquals(116, score.score)
        assertEquals(30, score.combo)
    }
}
