package com.example.prm_project.ui.record

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.prm_project.ui.theme.Prm_projectTheme
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
/** 지정한 날짜 범위의 잔디를 월요일부터 일요일 순서로 보여 준다. */
@Composable
fun ExerciseGrassScreen(
    from: LocalDate,
    to: LocalDate,
    dailyLevels: Map<LocalDate, Int>,
    modifier: Modifier = Modifier,
) {
    require(!to.isBefore(from))
    val start = from.toEpochDay()
    val end = to.toEpochDay()
    val firstMonday = start - (from.dayOfWeek.value - 1)
    val datePattern = if (from.year == to.year) "M월 d일" else "yyyy년 M월 d일"
    val dateFormat = DateTimeFormatter.ofPattern(datePattern, Locale.KOREAN)
    val colors = MaterialTheme.colorScheme
    val weekdayStyle = MaterialTheme.typography.labelSmall
    val weekdays = listOf("월", "화", "수", "목", "금", "토", "일")
    val textMeasurer = rememberTextMeasurer()
    val labelSizePx = weekdays.maxOf { label ->
        textMeasurer.measure(label, weekdayStyle).size.let { maxOf(it.width, it.height) }
    }
    val cellSize = maxOf(20.dp, with(LocalDensity.current) { labelSizePx.toDp() } + 4.dp)
    Column(
        modifier = modifier.padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("운동 잔디", style = MaterialTheme.typography.headlineMedium)
        Text("${dateFormat.format(from)} ~ ${dateFormat.format(to)}")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                weekdays.forEach { label ->
                    Box(Modifier.size(cellSize), contentAlignment = Alignment.Center) {
                        Text(label, Modifier.wrapContentSize(unbounded = true), style = weekdayStyle, maxLines = 1)
                    }
                }
            }
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                (firstMonday..end step 7).forEach { monday ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        repeat(7) { weekday ->
                            val epochDay = monday + weekday
                            if (epochDay in start..end) {
                                val date = LocalDate.ofEpochDay(epochDay)
                                val exercised = (dailyLevels[date] ?: 0) > 0
                                val color = if (exercised) colors.primary.copy(alpha = 0.35f) else colors.surfaceVariant
                                val description = if (exercised) "운동함" else "운동 기록 없음"
                                Box(
                                    Modifier.size(cellSize)
                                        .background(color, RoundedCornerShape(4.dp))
                                        .semantics { contentDescription = "${dateFormat.format(date)}, $description" },
                                )
                            } else {
                                Box(Modifier.size(cellSize))
                            }
                        }
                    }
                }
            }
        }
    }
}
/** 가짜 60일 기록으로 날짜 칸의 배치를 확인한다. */
@Preview(showBackground = true)
@Composable
internal fun ExerciseGrassPreview() {
    val from = LocalDate.of(2026, 9, 25)
    val days = (0L until 60).associate { offset ->
        from.plusDays(offset) to if (offset % 7 < 4 || offset % 11 == 0L) 1 else 0
    }
    Prm_projectTheme {
        Surface { ExerciseGrassScreen(from, from.plusDays(59), days) }
    }
}
