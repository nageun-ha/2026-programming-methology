package com.example.prm_project.judge

import com.example.prm_project.model.ChartItem
import com.example.prm_project.model.ExercisePhase
import java.time.LocalDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DemoChartTest {

    private val poseIds = DEMO_CHART.items.filterIsInstance<ChartItem.Pose>().map { it.poseId }
    private val totalBeats = DEMO_CHART.items.sumOf { it.beats }

    @Test
    fun `채보의 모든 poseId가 목표 자세 목록에 있다`() {
        val targetIds = TARGET_POSES.map { it.id }.toSet()
        assertTrue(poseIds.filterNot { it in targetIds }.isEmpty())
    }

    @Test
    fun `확정된 4개 자세가 모두 한 번 이상 나온다`() {
        assertEquals(TARGET_POSES.map { it.id }.toSet(), poseIds.toSet())
    }

    @Test
    fun `전체 길이가 40초에서 90초 사이다`() {
        val seconds = totalBeats * 60.0 / DEMO_CHART.bpm
        assertTrue("전체 길이 ${seconds}초", seconds in 40.0..90.0)
    }

    @Test
    fun `실제 세션에 넣고 시작하면 예외 없이 끝까지 자세 박자마다 판정한다`() = runTest {
        val session = RealExerciseSession(
            scope = backgroundScope,
            frames = emptyFlow(),
            chart = DEMO_CHART,
            poses = TARGET_POSES.associateBy { it.id },
            clock = { testScheduler.currentTime },
            today = { LocalDate.of(2026, 12, 10) },
        )

        session.start()
        advanceTimeBy(totalBeats * 60_000L / DEMO_CHART.bpm)
        runCurrent()

        assertEquals(ExercisePhase.FINISHED, session.state.value.phase)
        val poseBeats = DEMO_CHART.items.filterIsInstance<ChartItem.Pose>().sumOf { it.beats }
        assertEquals(poseBeats, session.stop().judgedCount)
    }
}
