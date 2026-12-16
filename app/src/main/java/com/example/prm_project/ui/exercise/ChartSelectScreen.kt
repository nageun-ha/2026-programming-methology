package com.example.prm_project.ui.exercise

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.prm_project.judge.CHART_OPTIONS
import com.example.prm_project.judge.CHART_SHUFFLE
import com.example.prm_project.judge.ChartOption
import com.example.prm_project.judge.seconds
import com.example.prm_project.model.ChartItem
import com.example.prm_project.ui.theme.Prm_projectTheme

/** 운동 시작 전에 할 채보를 고른다. 고르면 [onSelect]에 채보 id를 넘긴다. */
@Composable
fun ChartSelectScreen(
    onSelect: (String) -> Unit,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    title: String = "무엇을 할까요?",
    backLabel: String = "홈",
    header: @Composable ColumnScope.() -> Unit = {},
) {
    Column(
        modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(title, style = MaterialTheme.typography.headlineMedium)
        header()
        CHART_OPTIONS.forEach { option -> ChartCard(option) { onSelect(option.id) } }
        if (onBack != null) TextButton(onClick = onBack) { Text(backLabel) }
    }
}

@Composable
private fun ChartCard(option: ChartOption, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth(), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(option.title, style = MaterialTheme.typography.titleLarge)
            Text(option.description, style = MaterialTheme.typography.bodyMedium)
            Text(summary(option), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** "약 47초 · 자세 8번 · BPM 60". 무작위 채보는 길이가 바뀌므로 대략만 적는다. */
private fun summary(option: ChartOption): String {
    val chart = option.build(0L)
    val poses = chart.items.count { it is ChartItem.Pose }
    val length = if (option.id == CHART_SHUFFLE) "약 1분" else "약 ${chart.seconds()}초"
    return "$length · 자세 ${poses}번 · BPM ${chart.bpm}"
}

@Preview(showBackground = true, widthDp = 360, heightDp = 780)
@Composable
private fun ChartSelectPreview() = Prm_projectTheme {
    Surface { ChartSelectScreen(onSelect = {}, onBack = {}) }
}
