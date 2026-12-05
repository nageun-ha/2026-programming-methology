package com.example.prm_project.ui.exercise

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import com.example.prm_project.judge.FakeExerciseSession
import com.example.prm_project.judge.FramingHint
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** 화면 복원과 준비 중 취소가 운동 기록을 올바르게 처리하는지 검증한다. */
class ReadyLifecycleReviewTest {
    @get:Rule val compose = createComposeRule()

    /** 준비 설정을 바꾸면 같은 화면에서도 남은 초 표시가 갱신된다. */
    @Test fun updatedDurationChangesRemainingTime() {
        compose.mainClock.autoAdvance = false
        val duration = mutableStateOf(3_000L)
        val factory = ExerciseViewModel.factory(FakeExerciseSession.DEFAULT_CHART) { scope, chart ->
            FakeExerciseSession(scope, chart = chart)
        }
        compose.setContent {
            ExerciseScreen(factory, onFinished = {}, framingHint = FramingHint.STEP_BACK,
                readyDurationMs = duration.value)
        }
        compose.mainClock.advanceTimeBy(100)
        compose.onNodeWithText("3").assertIsDisplayed()
        compose.runOnIdle { duration.value = 5_000L }
        compose.mainClock.advanceTimeBy(100)
        compose.onNodeWithText("5").assertIsDisplayed()
    }

    /** 화면을 제거한 뒤 같은 운동으로 복원해도 남은 시간이 이어진다. */
    @Test
    fun recreatedScreenKeepsRemainingTime() {
        compose.mainClock.autoAdvance = false
        val visible = mutableStateOf(true)
        val chart = FakeExerciseSession.DEFAULT_CHART
        val factory = ExerciseViewModel.factory(chart) { scope, value -> FakeExerciseSession(scope, chart = value) }
        val model = ExerciseViewModel(chart) { scope, value -> FakeExerciseSession(scope, chart = value) }
        compose.setContent {
            val holder = rememberSaveableStateHolder()
            if (visible.value) holder.SaveableStateProvider("workout") {
                ExerciseScreen(factory, onFinished = {}, sessionKey = "workout", viewModel = model)
            }
        }
        compose.mainClock.advanceTimeBy(1_500)
        compose.onNodeWithText("2").assertIsDisplayed()
        compose.runOnIdle { visible.value = false }
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithContentDescription("운동 종료").assertDoesNotExist()
        compose.runOnIdle { visible.value = true }
        compose.mainClock.advanceTimeBy(32)
        compose.onNodeWithText("2").assertIsDisplayed()
    }

    /** 준비 단계의 종료는 취소만 전달하며 빈 기록을 만들지 않는다. */
    @Test
    fun cancellingBeforeStartDoesNotEmitRecord() {
        compose.mainClock.autoAdvance = false
        var finished = 0
        var cancelled = 0
        val factory = ExerciseViewModel.factory(FakeExerciseSession.DEFAULT_CHART) { scope, chart ->
            FakeExerciseSession(scope, chart = chart)
        }
        compose.setContent {
            ExerciseScreen(factory, onFinished = { finished++ }, framingHint = FramingHint.STEP_BACK,
                onCancelReady = { cancelled++ })
        }
        compose.mainClock.advanceTimeBy(5_000)
        compose.onNodeWithText("3").assertIsDisplayed()
        compose.onNodeWithContentDescription("운동 종료").performClick()
        compose.mainClock.advanceTimeBy(500)
        compose.runOnIdle {
            assertEquals(1, cancelled)
            assertEquals(0, finished)
        }
    }
}
