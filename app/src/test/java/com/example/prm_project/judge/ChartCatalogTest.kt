package com.example.prm_project.judge

import com.example.prm_project.model.ChartItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartCatalogTest {

    private val targetIds = TARGET_POSES.map { it.id }.toSet()

    @Test
    fun `모든 채보는 목표 자세만 쓰고 30초에서 90초 사이다`() {
        CHART_OPTIONS.forEach { option ->
            (0L..20L).map(option.build).forEach { chart ->
                val ids = chart.items.filterIsInstance<ChartItem.Pose>().map { it.poseId }
                assertTrue(option.id, ids.isNotEmpty() && ids.all { it in targetIds })
                assertTrue("${option.id} ${chart.seconds()}초", chart.seconds() in 30..90)
            }
        }
    }

    @Test
    fun `자세 사이에는 항상 휴식이 있어 자세가 따로 보인다`() {
        CHART_OPTIONS.forEach { option ->
            option.build(7L).items.zipWithNext().forEach { (a, b) ->
                assertTrue(option.id, !(a is ChartItem.Pose && b is ChartItem.Pose))
            }
        }
    }

    @Test
    fun `채보 id는 서로 다르고 없는 id는 기본 채보다`() {
        assertEquals(CHART_OPTIONS.size, CHART_OPTIONS.map { it.id }.toSet().size)
        assertEquals(CHART_OPTIONS.first(), chartOption("없는 채보"))
        assertEquals(CHART_OPTIONS.first(), chartOption(null))
    }

    @Test
    fun `무작위 채보는 seed가 같으면 같고 다르면 바뀐다`() {
        assertEquals(shuffledChart(42L), shuffledChart(42L))
        assertNotEquals(shuffledChart(1L), shuffledChart(2L))
    }

    @Test
    fun `무작위 채보는 네 자세를 세 번씩 하고 같은 자세가 연달아 나오지 않는다`() {
        (0L..200L).forEach { seed ->
            val ids = shuffledChart(seed).items.filterIsInstance<ChartItem.Pose>().map { it.poseId }
            assertEquals(targetIds.associateWith { 3 }, ids.groupingBy { it }.eachCount())
            assertTrue("seed $seed: $ids", ids.zipWithNext().none { (a, b) -> a == b })
        }
    }

    @Test
    fun `방에 저장한 채보 값으로 같은 채보를 만든다`() {
        val pick = ChartPick(CHART_SHUFFLE, -7L)
        assertEquals(pick, ChartPick.decode(pick.encode()))
        assertEquals(pick.chart(), ChartPick.decode(pick.encode()).chart())
        assertEquals("tempo", ChartPick.random("tempo").id)
    }

    @Test
    fun `채보가 없거나 모르는 방은 기본 채보다`() {
        assertEquals(ChartPick.DEFAULT, ChartPick.decode(null))
        assertEquals(ChartPick.DEFAULT, ChartPick.decode("없는:1"))
        assertEquals(ChartPick("tempo", 0L), ChartPick.decode("tempo"))
        assertEquals(DEMO_CHART, ChartPick.DEFAULT.chart())
    }
}
