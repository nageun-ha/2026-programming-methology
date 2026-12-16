package com.example.prm_project.ui.result

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.prm_project.clip.ClipStatus
import com.example.prm_project.clip.LatestClip
import com.example.prm_project.ui.theme.Prm_projectTheme
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 실패한 클립에서 결과 화면의 안내를 검증한다. */
@RunWith(AndroidJUnit4::class)
class ClipFailureFeedbackTest {
    @get:Rule
    val compose = createComposeRule()

    /** 실패를 설명하고 사용할 수 없는 저장 버튼을 숨긴다. */
    @Test
    fun showsFeedbackWhenClipRecordingFails() {
        val clip = File("clip-failure-test.mp4")
        LatestClip.begin(clip)
        try {
            LatestClip.update(clip, ClipStatus.Failed)
            compose.setContent { Prm_projectTheme { ClipActions() } }

            compose.onNodeWithText("운동 클립을 녹화하지 못했어요").assertIsDisplayed()
            compose.onNodeWithText("클립 저장").assertDoesNotExist()
        } finally {
            LatestClip.reset()
        }
    }
}
