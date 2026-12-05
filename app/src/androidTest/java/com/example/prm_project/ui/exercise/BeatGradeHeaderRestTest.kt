package com.example.prm_project.ui.exercise

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.example.prm_project.model.Chart
import com.example.prm_project.model.ChartItem
import com.example.prm_project.model.ExercisePhase
import com.example.prm_project.model.ExerciseState
import com.example.prm_project.model.Grade
import com.example.prm_project.model.JudgeResult
import com.example.prm_project.ui.theme.Prm_projectTheme
import org.junit.Rule
import org.junit.Test

class BeatGradeHeaderRestTest {
    @get:Rule
    val rule = createComposeRule()

    /** 120 BPM에서 1박자 휴식 중 도착한 지연 판정이 복귀 직후 보이지 않는지 확인한다. */
    @Test
    fun lateResultArrivingDuringRestIsNotShownAfterResume() {
        val chart = Chart(120, listOf(ChartItem.Pose("squat", 6), ChartItem.Rest(1), ChartItem.Pose("squat", 2)))
        val playing = ExerciseState.INITIAL.copy(
            phase = ExercisePhase.PLAYING,
            startedAtMs = 1L,
            beatIndex = 5,
            beatTimeMs = 2_500L,
        )
        var state by mutableStateOf(playing)
        rule.mainClock.autoAdvance = false
        rule.setContent { Prm_projectTheme { ExerciseLayout(chart, state, progress = 0.6f, onStop = {}) } }

        rule.runOnUiThread { state = playing.copy(phase = ExercisePhase.REST, chartIndex = 1, beatIndex = 6, beatTimeMs = 3_000L) }
        rule.mainClock.advanceTimeByFrame()
        rule.runOnUiThread { state = state.copy(lastResult = JudgeResult("squat", Grade.GREAT, false, 5, 3_100L)) }
        rule.mainClock.advanceTimeBy(500)
        rule.runOnUiThread { state = state.copy(phase = ExercisePhase.PLAYING, chartIndex = 2, beatIndex = 7, beatTimeMs = 3_500L) }
        rule.mainClock.advanceTimeBy(50)

        rule.onNodeWithText("GREAT").assertDoesNotExist()
    }

    /** 180 BPM에서 휴식 직전에 받은 판정이 1박자 휴식 뒤 다시 보이지 않는지 확인한다. */
    @Test
    fun resultShownBeforeShortRestIsNotShownAfterResume() {
        val chart = Chart(180, listOf(ChartItem.Pose("squat", 6), ChartItem.Rest(1), ChartItem.Pose("squat", 2)))
        var state by mutableStateOf(ExerciseState.INITIAL.copy(phase = ExercisePhase.PLAYING, startedAtMs = 1L, beatIndex = 5))
        rule.mainClock.autoAdvance = false
        rule.setContent { Prm_projectTheme { ExerciseLayout(chart, state, progress = 0.6f, onStop = {}) } }

        rule.runOnUiThread { state = state.copy(lastResult = JudgeResult("squat", Grade.GREAT, false, 5, 1_667L)) }
        rule.mainClock.advanceTimeBy(333)
        rule.runOnUiThread { state = state.copy(phase = ExercisePhase.REST, chartIndex = 1, beatIndex = 6) }
        rule.mainClock.advanceTimeBy(334)
        rule.runOnUiThread { state = state.copy(phase = ExercisePhase.PLAYING, chartIndex = 2, beatIndex = 7) }
        rule.mainClock.advanceTimeBy(30)

        rule.onNodeWithText("GREAT").assertDoesNotExist()
    }

    /** 진행 중 도착한 판정은 그대로 표시되는지 확인한다. */
    @Test
    fun resultArrivingWhilePlayingIsShown() {
        val chart = Chart(120, listOf(ChartItem.Pose("squat", 6), ChartItem.Rest(1), ChartItem.Pose("squat", 2)))
        val playing = ExerciseState.INITIAL.copy(
            phase = ExercisePhase.PLAYING,
            startedAtMs = 1L,
            beatIndex = 4,
            beatTimeMs = 2_000L,
        )
        var state by mutableStateOf(playing)
        rule.mainClock.autoAdvance = false
        rule.setContent { Prm_projectTheme { ExerciseLayout(chart, state, progress = 0.6f, onStop = {}) } }

        rule.runOnUiThread { state = state.copy(lastResult = JudgeResult("squat", Grade.GREAT, false, 4, 2_100L)) }
        rule.mainClock.advanceTimeBy(50)

        rule.onNodeWithText("GREAT").assertExists()
    }
}
