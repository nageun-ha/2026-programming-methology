package com.example.prm_project.ui.result

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.prm_project.judge.FakeExerciseSession
import com.example.prm_project.model.Chart
import com.example.prm_project.model.ChartItem
import com.example.prm_project.model.ExercisePhase
import com.example.prm_project.ui.theme.Prm_projectTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FakeExerciseResultTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun rendersCompletedFakeSessionGradesAsNumbers() {
        val record = runBlocking {
            val chart = Chart(bpm = 120, items = listOf(ChartItem.Pose("fake", 1)))
            val session = FakeExerciseSession(scope = this, chart = chart)
            session.start()
            withTimeout(5_000) { session.state.first { it.phase == ExercisePhase.FINISHED } }
            session.stop()
        }
        compose.setContent { Prm_projectTheme { ExerciseResultScreen(record) } }

        compose.onNodeWithText("Perfect").assertIsDisplayed()
        compose.onNodeWithText("1회").assertIsDisplayed()
        compose.onNodeWithText("Miss").assertIsDisplayed()
        compose.onNodeWithText("—").assertDoesNotExist()
    }
}
