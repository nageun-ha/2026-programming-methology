package com.example.prm_project.ui.exercise

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.prm_project.MainActivity
import org.junit.Rule
import org.junit.Test

/** Verifies cancellation through the production navigation route. */
class ReadyCancelNavigationTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    /** Confirming cancellation during preparation returns to the home screen. */
    @Test
    fun cancelBeforeStartReturnsHome() {
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("운동 시작").performClick()
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("자세를 유지해 주세요").assertIsDisplayed()
        compose.onNodeWithContentDescription("운동 종료").performClick()
        compose.mainClock.advanceTimeBy(300)
        compose.onNodeWithText("운동을 그만할까요?").assertIsDisplayed()
        compose.onNodeWithText("나가기").performClick()
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("운동 시작").assertIsDisplayed()
    }
}
