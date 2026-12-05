package com.example.prm_project.ui.record

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import com.example.prm_project.data.monthlyBars
import com.example.prm_project.model.ExerciseRecord
import com.example.prm_project.ui.theme.Prm_projectTheme
import java.time.YearMonth
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

/** 월별 화면이 잘못된 시간과 큰 글꼴을 처리하는지 검증한다. */
class MonthlyBarsReviewTest {
    @get:Rule val compose = createComposeRule()

    /** 유효한 기록은 유지하고 눈금은 정수 초로 표시한다. */
    @Test
    fun showsIntegerTicksAtLargeFontSizeWithNegativeLegacyRecord() {
        val month = YearMonth.of(2026, 12)
        val records = listOf(
            ExerciseRecord(month.atDay(4), 11, 0, 0, 0),
            ExerciseRecord(month.atDay(4), -1, 0, 0, 0),
        )
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                Prm_projectTheme { MonthlyBarsScreen(month, monthlyBars(records, month)) }
            }
        }
        listOf("11초", "8초", "6초", "3초", "0초").forEach {
            compose.onNodeWithText(it).assertIsDisplayed()
        }
        compose.onNodeWithContentDescription("4일 11초").assertIsDisplayed()
    }

    /** 글꼴을 두 배로 설정해도 각 요일 문자가 잘리지 않는다. */
    @Test
    fun grassWeekdaysFitAtLargeFontSize() {
        val day = YearMonth.of(2026, 12).atDay(1)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                Prm_projectTheme { ExerciseGrassScreen(day, day.plusDays(6), emptyMap()) }
            }
        }
        listOf("월", "화", "수", "목", "금", "토", "일").forEach { label ->
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(label).assertIsDisplayed()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            assertEquals(label, label.length, layout.getLineEnd(0, visibleEnd = true))
            val glyph = layout.getBoundingBox(0)
            assertTrue("$label glyph $glyph within ${layout.size}",
                glyph.left >= -1 && glyph.top >= -1 &&
                    glyph.right <= layout.size.width + 1 && glyph.bottom <= layout.size.height + 1)
        }
    }
}
