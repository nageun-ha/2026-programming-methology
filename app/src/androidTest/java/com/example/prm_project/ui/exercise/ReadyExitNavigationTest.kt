package com.example.prm_project.ui.exercise

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.prm_project.MainActivity
import org.junit.Rule
import org.junit.Test

/** 실제 홈과 운동 화면 사이의 준비 중 종료를 검증한다. */
class ReadyExitNavigationTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    /** 확인창을 닫으면 준비를 계속하고, 나가기를 누르면 홈으로 돌아간다. */
    @Test
    fun readyStopUsesTheExitConfirmation() {
        compose.onNodeWithText("운동 시작").assertIsDisplayed()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("운동 시작").performClick()
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("3", substring = false).assertIsDisplayed()
        compose.onNodeWithContentDescription("운동 종료").performClick()
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("운동을 그만할까요?").assertIsDisplayed()
        compose.onNodeWithText("계속하기").performClick()
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("3", substring = false).assertIsDisplayed()

        compose.onNodeWithContentDescription("운동 종료").performClick()
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("나가기", substring = false).performClick()
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("운동 시작").assertIsDisplayed()
    }
}
