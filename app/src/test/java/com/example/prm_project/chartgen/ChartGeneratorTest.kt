package com.example.prm_project.chartgen

import com.example.prm_project.judge.GradeThresholds
import com.example.prm_project.judge.JOINT_ANGLES
import com.example.prm_project.judge.matchRate
import com.example.prm_project.model.ChartItem
import com.example.prm_project.model.Joint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartGeneratorTest {
    private val base = JOINT_ANGLES.keys.associateWith { 160f } // 실제 angles()가 내는 8개 관절
    private val pushDown = base + mapOf(Joint.LEFT_ELBOW to 90f, Joint.RIGHT_ELBOW to 90f)
    private val pushUp = base + mapOf(Joint.LEFT_ELBOW to 170f, Joint.RIGHT_ELBOW to 170f)

    /** 자세를 [Seg.holdMs] 동안 유지하고 [Seg.moveMs] 동안 다음 자세로 선형 이동하는 10fps 시계열. */
    private data class Seg(val angles: Map<Joint, Float>, val holdMs: Long, val moveMs: Long = 0)

    private fun track(segs: List<Seg>): List<AngleSample> {
        val out = mutableListOf<AngleSample>()
        var t = 0L
        segs.forEachIndexed { i, seg ->
            repeat((seg.holdMs / 100).toInt()) { out += AngleSample(t, seg.angles); t += 100 }
            val next = segs.getOrNull(i + 1)?.angles ?: return@forEachIndexed
            val steps = (seg.moveMs / 100).toInt()
            for (k in 1..steps) {
                val f = k / (steps + 1f)
                out += AngleSample(t, seg.angles.mapValues { (j, a) -> a + (next.getValue(j) - a) * f }); t += 100
            }
        }
        return out
    }

    private fun pushups(reps: Int, holdMs: Long, moveMs: Long) =
        List(reps) { listOf(Seg(pushDown, holdMs, moveMs), Seg(pushUp, holdMs, moveMs)) }.flatten()

    @Test
    fun `T1 팔굽혀펴기는 팔꿈치만 판정하는 새 자세 두 개의 1박 반복이 된다`() {
        val g = generateChart(track(pushups(reps = 5, holdMs = 1000, moveMs = 0)), "p")

        assertEquals(2, g.poses.size)
        g.poses.forEach { assertEquals(setOf(Joint.LEFT_ELBOW, Joint.RIGHT_ELBOW), it.targetAngles.keys) }
        val (down, up) = g.poses.map { it.id }
        val expected = listOf(ChartItem.Rest(3)) + List(5) { listOf(ChartItem.Pose(down, 1), ChartItem.Pose(up, 1)) }.flatten()
        assertEquals(expected, g.chart.items)
    }

    @Test
    fun `T2 기존 스쿼트와 맞는 자세는 기존 id를 쓴다`() {
        val squat = base + mapOf(Joint.LEFT_SHOULDER to 125f, Joint.LEFT_HIP to 75f, Joint.LEFT_KNEE to 80f)
        val stand = base + mapOf(Joint.LEFT_SHOULDER to 10f, Joint.LEFT_HIP to 175f, Joint.LEFT_KNEE to 178f)
        val g = generateChart(track(List(3) { listOf(Seg(squat, 4000), Seg(stand, 2000)) }.flatten()), "s")

        val items = g.chart.items.drop(1)
        assertEquals(ChartItem.Pose("squat", 4), items[0])
        assertTrue(g.poses.any { it.id == "squat" })
        assertEquals(6, items.size)
    }

    @Test
    fun `T3 앞쪽 준비 동작은 채보에서 빠진다`() {
        val warmup = listOf(80f, 120f, 40f).map { a -> Seg(base + mapOf(Joint.LEFT_KNEE to a, Joint.LEFT_HIP to a), 500) }
        val plain = generateChart(track(pushups(5, 1000, 0)), "p")
        val withWarmup = generateChart(track(warmup + pushups(5, 1000, 0)), "p")

        assertEquals(plain.chart, withWarmup.chart)
    }

    @Test
    fun `T4 올라간 자세를 내려간 자세로 판정하면 GREAT 미만이다`() {
        val g = generateChart(track(pushups(5, 1000, 0)), "p")
        val down = g.poses.single { it.targetAngles.getValue(Joint.LEFT_ELBOW) < 130f }

        assertTrue(matchRate(pushUp, down) < GradeThresholds.GREAT_MIN)
        assertTrue(matchRate(pushDown, down) >= GradeThresholds.PERFECT_MIN)
    }

    @Test
    fun `T5 한 반복 길이를 박 수로 반올림한다`() {
        fun beatsPerRep(holdMs: Long, moveMs: Long): Int {
            val items = generateChart(track(pushups(5, holdMs, moveMs)), "p").chart.items.drop(1)
            return (items.sumOf { it.beats } + 1) / 5 // 마지막 반복의 꼬리 휴식은 잘리므로 1을 더해 맞춘다
        }
        assertEquals(2, beatsPerRep(holdMs = 800, moveMs = 200))
        assertEquals(3, beatsPerRep(holdMs = 1000, moveMs = 500))
    }
}
