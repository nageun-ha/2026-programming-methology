package com.example.prm_project.ui.exercise

import com.example.prm_project.model.Chart
import com.example.prm_project.model.ChartItem
import com.example.prm_project.model.ExercisePhase
import com.example.prm_project.model.ExerciseState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PoseComparePanelTest {
    private val chart = Chart(60, listOf(ChartItem.Rest(1), ChartItem.Pose("a", 2), ChartItem.Rest(1), ChartItem.Pose("b", 2)))

    @Test
    fun `준비 중에는 첫 자세를 다음 자세로 보여 준다`() = assertEquals("a" to false, comparePose(chart, ExerciseState.INITIAL))

    @Test
    fun `운동 중에는 지금 칸의 자세를 모범으로 보여 준다`() =
        assertEquals("b" to true, comparePose(chart, ExerciseState.INITIAL.copy(phase = ExercisePhase.PLAYING, chartIndex = 3)))

    @Test
    fun `휴식 중에는 휴식 뒤 자세를 다음 자세로 보여 준다`() =
        assertEquals("b" to false, comparePose(chart, ExerciseState.INITIAL.copy(phase = ExercisePhase.REST, chartIndex = 2)))

    @Test
    fun `종료하면 모범 자세가 없다`() =
        assertNull(comparePose(chart, ExerciseState.INITIAL.copy(phase = ExercisePhase.FINISHED, chartIndex = 3)))
}
