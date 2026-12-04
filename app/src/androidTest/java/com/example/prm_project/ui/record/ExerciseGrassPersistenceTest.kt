package com.example.prm_project.ui.record

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.prm_project.data.RecordDatabase
import com.example.prm_project.data.RecordRepository
import com.example.prm_project.model.ExerciseRecord
import com.example.prm_project.ui.theme.Prm_projectTheme
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 실제 기록 재조회와 잔디 날짜 배치를 검증한다. */
@RunWith(AndroidJUnit4::class)
class ExerciseGrassPersistenceTest {
    @get:Rule
    val compose = createComposeRule()

    /** DB를 닫았다 다시 열어도 완료한 날을 표시한다. */
    @Test
    fun showsCompletedDayAfterReopeningTheOnDiskDatabase() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val databaseName = "grass-test-${UUID.randomUUID()}.db"
        val today = LocalDate.of(2026, 12, 4)
        val filledCell = "12월 4일, 운동함"
        val emptyCell = "12월 3일, 운동 기록 없음"
        try {
            val original = Room.databaseBuilder(context, RecordDatabase::class.java, databaseName).build()
            try {
                runBlocking {
                    RecordRepository(original.exerciseRecordDao()).save(ExerciseRecord(today, 11, 9, 5, 0))
                }
            } finally {
                original.close()
            }

            val reopened = Room.databaseBuilder(context, RecordDatabase::class.java, databaseName).build()
            try {
                val repository = RecordRepository(reopened.exerciseRecordDao())
                compose.setContent {
                    Prm_projectTheme { ExerciseGrassRoute(repository, today = today) }
                }
                compose.waitUntil(5_000) {
                    compose.onAllNodesWithContentDescription(filledCell).fetchSemanticsNodes().isNotEmpty()
                }
                compose.onNodeWithContentDescription(filledCell).assertIsDisplayed()
                compose.onNodeWithContentDescription(emptyCell).assertIsDisplayed()
            } finally {
                reopened.close()
            }
        } finally {
            context.deleteDatabase(databaseName)
        }
    }

    /** 일요일 다음 날은 새 열의 월요일에 놓이며 연도도 표시한다. */
    @Test
    fun laysOutSundayAndMondayAcrossYearBoundary() {
        val sunday = LocalDate.of(2028, 12, 31)
        val monday = sunday.plusDays(1)
        compose.setContent {
            Prm_projectTheme { ExerciseGrassScreen(sunday, monday, emptyMap()) }
        }
        val sundayCell = compose.onNodeWithContentDescription("2028년 12월 31일, 운동 기록 없음")
            .fetchSemanticsNode().boundsInRoot
        val mondayCell = compose.onNodeWithContentDescription("2029년 1월 1일, 운동 기록 없음")
            .fetchSemanticsNode().boundsInRoot
        assertTrue(mondayCell.left > sundayCell.left && mondayCell.top < sundayCell.top)
    }
}
