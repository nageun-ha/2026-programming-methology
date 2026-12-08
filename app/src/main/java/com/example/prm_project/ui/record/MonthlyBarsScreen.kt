package com.example.prm_project.ui.record

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.prm_project.ui.theme.Prm_projectTheme
import java.text.NumberFormat
import java.time.YearMonth

/** [dailyDurationSec]의 첫 항목이 해당 월의 1일에 대응한다. */
@Composable
fun MonthlyBarsScreen(
    month: YearMonth,
    dailyDurationSec: List<Long>,
    modifier: Modifier = Modifier,
) {
    require(dailyDurationSec.size == month.lengthOfMonth())
    val maximum = dailyDurationSec.max().coerceAtLeast(0)
    val colors = MaterialTheme.colorScheme

    Column(
        modifier = modifier.padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("월별 운동 기록", style = MaterialTheme.typography.headlineMedium)
        Text("${month.year}년 ${month.monthValue}월")
        Text("운동 시간", style = MaterialTheme.typography.titleMedium)
        if (maximum == 0L) {
            Text("이번 달 운동 기록 없음")
        } else {
            val quarter = maximum.toBigDecimal().divide(4.toBigDecimal())
            val secondsFormat = NumberFormat.getIntegerInstance()
            val labelStyle = MaterialTheme.typography.labelMedium
            val labelHeight = with(LocalDensity.current) { labelStyle.lineHeight.toDp() } + 4.dp
            val plotHeight = maxOf(160.dp, labelHeight * 4)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(
                    modifier = Modifier.height(plotHeight + labelHeight),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    (4 downTo 0).forEach { step ->
                        val seconds = secondsFormat.format(quarter * step.toBigDecimal())
                        Box(Modifier.height(labelHeight), contentAlignment = Alignment.CenterStart) {
                            Text("${seconds}초", style = labelStyle, maxLines = 1)
                        }
                    }
                }
                Column(Modifier.weight(1f)) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = labelHeight / 2)
                            .height(plotHeight)
                            .semantics {
                                contentDescription = dailyDurationSec.mapIndexedNotNull { index, value ->
                                    if (value > 0) "${index + 1}일 ${value}초" else null
                                }.joinToString(", ")
                            },
                    ) {
                        for (tickIndex in 0..4) {
                            val y = size.height * tickIndex / 4
                            drawLine(colors.outlineVariant, Offset(0f, y), Offset(size.width, y))
                        }
                        val slotWidth = size.width / dailyDurationSec.size
                        val barWidth = slotWidth * 0.72f
                        dailyDurationSec.forEachIndexed { index, value ->
                            val ratio = (value.coerceAtLeast(0).toDouble() / maximum).toFloat()
                            val height = size.height * ratio
                            drawRect(
                                color = colors.primary,
                                topLeft = Offset(index * slotWidth + (slotWidth - barWidth) / 2, size.height - height),
                                size = Size(barWidth, height),
                            )
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("1일")
                        Text("${month.lengthOfMonth()}일")
                    }
                }
            }
        }
    }
}

@Preview(name = "운동 기록이 있는 달", showBackground = true)
@Composable
internal fun MonthlyBarsPreview() {
    Prm_projectTheme {
        Surface {
            MonthlyBarsScreen(
                month = YearMonth.of(2026, 11),
                dailyDurationSec = List(30) { if (it % 7 < 4) 1230L * (it % 6 + 1) + 2 else 0L },
            )
        }
    }
}

@Preview(name = "운동 기록이 없는 달", showBackground = true)
@Composable
internal fun EmptyMonthlyBarsPreview() {
    Prm_projectTheme {
        Surface {
            MonthlyBarsScreen(YearMonth.of(2026, 2), List(28) { 0L })
        }
    }
}
