package com.example.prm_project.ui.userchart

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.prm_project.chartgen.UserChart
import com.example.prm_project.chartgen.UserChartCodec
import com.example.prm_project.chartgen.VideoChartLimits
import com.example.prm_project.judge.allPoses
import com.example.prm_project.judge.seconds
import com.example.prm_project.judge.userCharts
import com.example.prm_project.model.ChartItem
import com.example.prm_project.routine.RoutineCodes
import com.example.prm_project.ui.exercise.drawPoseStick
import com.example.prm_project.ui.routine.RenameDialog

/** 채보 선택 화면의 "내 채보" 묶음. 카드를 누르면 [onStart]로 운동, 공유·삭제, 영상으로 만들기, 코드로 가져오기. */
@Composable
fun ColumnScope.UserChartSection(charts: UserChartViewModel, onStart: (String) -> Unit, onCreate: () -> Unit) {
    var importing by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    var renaming by rememberSaveable { mutableStateOf<String?>(null) }
    if (userCharts.isNotEmpty()) Text("내 채보", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
    userCharts.forEach { chart ->
        Card(onClick = { onStart(chart.id) }, modifier = Modifier.fillMaxWidth(), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
            Column(Modifier.padding(start = 20.dp, top = 16.dp, end = 8.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(chart.name, style = MaterialTheme.typography.titleLarge)
                PoseStrip(chart, small = true)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(summary(chart), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                    TextButton(onClick = { renaming = chart.id }) { Text("이름") }
                    TextButton(onClick = { charts.share(chart) }, enabled = !charts.busy) { Text("공유") }
                    TextButton(onClick = { deleting = chart.id }) { Text("삭제") }
                }
            }
        }
    }
    // 만들기·가져오기 버튼은 위 루틴 줄에 함께 있다(코드 하나로 루틴과 채보를 모두 받음)
    if (charts.busy) CircularProgressIndicator(Modifier.padding(4.dp))
    charts.message?.takeIf { !importing }?.let { Text(it, color = MaterialTheme.colorScheme.primary) }

    if (importing) ImportChartDialog(charts) { importing = false }
    userCharts.firstOrNull { it.id == renaming }?.let { chart ->
        RenameDialog("채보 이름 바꾸기", chart.name, UserChartCodec.NAME_MAX, onSave = { charts.rename(chart.id, it) }) { renaming = null }
    }
    charts.shared?.let { chart -> SharedChartDialog(chart) { charts.shared = null } }
    userCharts.firstOrNull { it.id == deleting }?.let { chart ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("'${chart.name}' 채보를 지울까요?") },
            text = { Text("이 기기에서만 지워져요. 공유한 코드로는 계속 받을 수 있어요.") },
            confirmButton = { TextButton(onClick = { charts.delete(chart.id); deleting = null }) { Text("지우기") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("취소") } },
        )
    }
}

private fun summary(chart: UserChart) =
    "약 ${chart.chart.seconds()}초 · 자세 ${chart.chart.items.count { it is ChartItem.Pose }}번 · BPM ${chart.chart.bpm}"

/** 갤러리 영상 고르기 → 기기 안에서 분석(진행률) → 미리보기·이름 → 저장. */
@Composable
// 추후 개선: 현재 분석 중 시스템 뒤로가기로 나가면 cancelAnalysis() 가 불리지 않아 분석이 화면 없이 계속 돈다.
//   계획: BackHandler 로 분석 중 뒤로가기를 "취소"와 같게 처리한다.
fun ChartCreateScreen(charts: UserChartViewModel, onDone: () -> Unit, modifier: Modifier = Modifier) {
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> uri?.let(charts::analyze) }
    Column(
        modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("채보 만들기", style = MaterialTheme.typography.headlineMedium)
        val progress = charts.progress
        val preview = charts.preview
        when {
            progress != null -> Column(
                Modifier.fillMaxWidth().padding(top = 48.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.size(160.dp),
                        strokeWidth = 12.dp,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    )
                    Text("${(progress * 100).toInt()}%", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                }
                Text("자세 찾는 중", style = MaterialTheme.typography.titleMedium)
                Text("영상은 폰 밖으로 나가지 않아요", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = charts::cancelAnalysis) { Text("취소") }
            }
            preview != null -> PreviewAndSave(preview, charts, onDone)
            else -> {
                Text(
                    "전신이 보이는 한 사람 영상 · 앞 ${VideoChartLimits.MAX_MS / 1000}초까지",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (charts.notFound) Text("자세를 찾지 못했어요", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.titleMedium)
                Button(onClick = { pick.launch("video/*") }) { Text("영상 고르기") }
                TextButton(onClick = { charts.discardPreview(); onDone() }) { Text("취소") }
            }
        }
    }
}

@Composable
private fun PreviewAndSave(preview: UserChart, charts: UserChartViewModel, onDone: () -> Unit) {
    var name by rememberSaveable(preview.id) { mutableStateOf(preview.name) }
    Text(summary(preview), style = MaterialTheme.typography.titleMedium)
    PoseStrip(preview, small = false)
    OutlinedTextField(
        value = name,
        onValueChange = { name = it.take(UserChartCodec.NAME_MAX) },
        label = { Text("채보 이름 (${UserChartCodec.NAME_MAX}자까지)") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { charts.savePreview(name, onDone) }, enabled = name.isNotBlank()) { Text("저장") }
        TextButton(onClick = charts::discardPreview) { Text("다시 고르기") }
    }
}

/** 채보 순서대로 자세 카드(채보 레인과 같은 막대 사람)와 박 수를 가로로 늘어놓는다. 휴식은 "쉼"으로 적는다. */
@Composable
private fun PoseStrip(chart: UserChart, small: Boolean) {
    val poses = allPoses() + chart.poses.associateBy { it.id }
    val colors = MaterialTheme.colorScheme
    val w = if (small) 36.dp else 64.dp
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        chart.chart.items.forEach { item ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val shape = RoundedCornerShape(8.dp)
                Box(Modifier.size(w, w * 1.2f).background(colors.surfaceVariant, shape).border(1.dp, colors.outline, shape)) {
                    Canvas(Modifier.fillMaxSize()) {
                        if (item is ChartItem.Pose) {
                            drawPoseStick(poses[item.poseId]?.boneDirections.orEmpty(), Offset.Zero, size, colors.onSurface, centered = true)
                        }
                    }
                }
                if (!small) Text(
                    if (item is ChartItem.Pose) "${item.beats}박" else "쉼 ${item.beats}박",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ImportChartDialog(charts: UserChartViewModel, onClose: () -> Unit) {
    var code by rememberSaveable { mutableStateOf("") }
    val normalized = RoutineCodes.normalize(code)
    AlertDialog(
        onDismissRequest = { if (!charts.busy) onClose() },
        title = { Text("코드로 채보 받기") },
        text = {
            OutlinedTextField(
                value = code,
                onValueChange = { code = it.take(RoutineCodes.LENGTH + 2); charts.clearMessage() },
                label = { Text("채보 공유 코드 6자리") },
                singleLine = true,
                enabled = !charts.busy,
                isError = charts.message != null,
                supportingText = charts.message?.let { { Text(it) } },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
            )
        },
        confirmButton = {
            TextButton(onClick = { charts.import(normalized, onClose) }, enabled = !charts.busy && RoutineCodes.isValid(normalized)) {
                Text(if (charts.busy) "받는 중" else "받기")
            }
        },
        dismissButton = { TextButton(onClick = onClose, enabled = !charts.busy) { Text("취소") } },
    )
}

@Composable
private fun SharedChartDialog(chart: UserChart, onClose: () -> Unit) {
    val context = LocalContext.current
    val code = chart.shareCode ?: return
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("'${chart.name}' 채보 코드") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(code, fontSize = 40.sp, fontWeight = FontWeight.Bold, letterSpacing = 6.sp)
                Text("친구가 운동 탭 → 코드로 가져오기에 이 코드를 넣으면 같은 채보를 할 수 있어요. 영상은 올라가지 않아요.")
            }
        },
        confirmButton = { TextButton(onClick = { shareText(context, chart, code) }) { Text("보내기") } },
        dismissButton = { TextButton(onClick = onClose) { Text("닫기") } },
    )
}

private fun shareText(context: Context, chart: UserChart, code: String) {
    val text = "POSE BEAT 채보 '${chart.name}'\n앱에서 운동 탭 → 코드로 가져오기: $code"
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, "채보 공유"))
}
