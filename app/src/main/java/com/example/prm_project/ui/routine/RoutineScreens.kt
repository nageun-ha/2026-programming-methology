package com.example.prm_project.ui.routine

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.prm_project.judge.allChartOptions
import com.example.prm_project.judge.chartOption
import com.example.prm_project.routine.Routine
import com.example.prm_project.routine.RoutineCodes
import com.example.prm_project.ui.theme.Prm_projectTheme

/** 채보 선택 화면 위쪽의 "내 루틴" 묶음. 루틴 시작·공유·삭제, 새 루틴 만들기, 코드로 가져오기를 한다. */
@Composable
@OptIn(ExperimentalLayoutApi::class)
fun ColumnScope.RoutineSection(
    routines: RoutineViewModel,
    onStart: (Routine) -> Unit,
    onCreate: () -> Unit,
    onCreateChart: () -> Unit = {},
) {
    var importing by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    var renaming by rememberSaveable { mutableStateOf<String?>(null) }
    routines.routines.forEach { routine ->
        Card(onClick = { onStart(routine) }, modifier = Modifier.fillMaxWidth(), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
            Column(Modifier.padding(start = 20.dp, top = 16.dp, end = 8.dp, bottom = 4.dp)) {
                Text(routine.name, style = MaterialTheme.typography.titleLarge)
                Text(routine.summary, style = MaterialTheme.typography.bodyMedium)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${routine.chartIds.size}개 채보", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                    TextButton(onClick = { renaming = routine.id }) { Text("이름") }
                    TextButton(onClick = { routines.share(routine) }, enabled = !routines.busy) { Text("공유") }
                    TextButton(onClick = { deleting = routine.id }) { Text("삭제") }
                }
            }
        }
    }
    // 만들기 두 가지와 가져오기를 한 줄에 둔다. 코드 하나로 루틴과 채보를 모두 받는다.
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        val pad = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
        @Composable
        fun label(text: String) = Text(text, maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelLarge)
        OutlinedButton(onClick = onCreate, Modifier.weight(1f), contentPadding = pad) { label("루틴 만들기") }
        OutlinedButton(onClick = onCreateChart, Modifier.weight(1f), contentPadding = pad) { label("채보 만들기") }
        OutlinedButton(
            onClick = { routines.clearMessage(); importing = true },
            Modifier.weight(1f),
            enabled = !routines.busy,
            contentPadding = pad,
        ) { label(if (routines.busy) "받는 중" else "코드로 가져오기") }
    }
    routines.message?.takeIf { !importing }?.let { Text(it, color = MaterialTheme.colorScheme.primary) }

    if (importing) ImportDialog(routines) { importing = false }
    routines.find(renaming)?.let { routine ->
        RenameDialog("루틴 이름 바꾸기", routine.name, Routine.NAME_MAX, onSave = { routines.rename(routine.id, it) }) { renaming = null }
    }
    routines.shared?.let { routine -> SharedCodeDialog(routine) { routines.shared = null } }
    routines.find(deleting)?.let { routine ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("'${routine.name}' 루틴을 지울까요?") },
            text = { Text("이 기기에서만 지워져요. 공유한 코드로는 계속 가져올 수 있어요.") },
            confirmButton = { TextButton(onClick = { routines.delete(routine.id); deleting = null }) { Text("지우기") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("취소") } },
        )
    }
}

@Composable
private fun ImportDialog(routines: RoutineViewModel, onClose: () -> Unit) {
    var code by rememberSaveable { mutableStateOf("") }
    val normalized = RoutineCodes.normalize(code)
    AlertDialog(
        onDismissRequest = { if (!routines.busy) onClose() },
        title = { Text("코드로 가져오기") },
        text = {
            OutlinedTextField(
                value = code,
                onValueChange = { code = it.take(RoutineCodes.LENGTH + 2); routines.clearMessage() },
                label = { Text("공유 코드 6자리") },
                singleLine = true,
                enabled = !routines.busy,
                isError = routines.message != null,
                supportingText = routines.message?.let { { Text(it) } },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { routines.import(normalized, onClose) },
                enabled = !routines.busy && RoutineCodes.isValid(normalized),
            ) { Text(if (routines.busy) "가져오는 중" else "가져오기") }
        },
        dismissButton = { TextButton(onClick = onClose, enabled = !routines.busy) { Text("취소") } },
    )
}

@Composable
private fun SharedCodeDialog(routine: Routine, onClose: () -> Unit) {
    val context = LocalContext.current
    val code = routine.shareCode ?: return
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("'${routine.name}' 공유 코드") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(code, fontSize = 40.sp, fontWeight = FontWeight.Bold, letterSpacing = 6.sp)
                Text("친구가 운동 시작 → 코드로 가져오기에 이 코드를 넣으면 같은 루틴을 할 수 있어요.")
            }
        },
        confirmButton = { TextButton(onClick = { shareText(context, routine, code) }) { Text("보내기") } },
        dismissButton = { TextButton(onClick = onClose) { Text("닫기") } },
    )
}

private fun shareText(context: Context, routine: Routine, code: String) {
    val text = "POSE BEAT 루틴 '${routine.name}' (${routine.summary})\n앱에서 운동 시작 → 코드로 가져오기: $code"
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, "루틴 공유"))
}

/** 이름을 정하고 채보를 눌러 순서대로 쌓는다. 쌓은 채보를 누르면 뺀다. */
@Composable
fun RoutineEditScreen(onSave: (String, List<String>) -> Unit, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    var name by rememberSaveable { mutableStateOf("") }
    val steps = rememberSaveable(saver = listSaver<String>()) { mutableStateListOf() }
    Column(
        modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("루틴 만들기", style = MaterialTheme.typography.headlineMedium)
        OutlinedTextField(
            value = name,
            onValueChange = { name = it.take(Routine.NAME_MAX) },
            label = { Text("루틴 이름 (${Routine.NAME_MAX}자까지)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Text("순서 (${steps.size}/${Routine.MAX_STEPS})", style = MaterialTheme.typography.titleMedium)
        if (steps.isEmpty()) Text("아래에서 채보를 눌러 순서대로 추가하세요.", style = MaterialTheme.typography.bodyMedium)
        steps.forEachIndexed { index, id ->
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${index + 1}. ${chartOption(id).title}", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { steps.removeAt(index) }) { Text("빼기") }
                }
            }
        }
        Text("채보 추가", style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            allChartOptions().forEach { option ->
                AssistChip(
                    onClick = { if (steps.size < Routine.MAX_STEPS) steps += option.id },
                    label = { Text("+ ${option.title}") },
                    enabled = steps.size < Routine.MAX_STEPS,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onSave(name, steps.toList()) }, enabled = name.isNotBlank() && steps.isNotEmpty()) { Text("저장") }
            TextButton(onClick = onCancel) { Text("취소") }
        }
    }
}

private fun <T : Any> listSaver() = androidx.compose.runtime.saveable.listSaver<MutableList<T>, T>(
    save = { it.toList() },
    restore = { mutableStateListOf<T>().apply { addAll(it) } },
)

@Preview(showBackground = true, widthDp = 360, heightDp = 780)
@Composable
private fun RoutineEditPreview() = Prm_projectTheme {
    Surface { RoutineEditScreen(onSave = { _, _ -> }, onCancel = {}) }
}

/** 이름 바꾸기 창. 이미 공유한 항목은 이 기기의 이름만 바뀐다(받은 사람에게는 공유할 때 이름). */
@Composable
internal fun RenameDialog(title: String, current: String, maxLength: Int, onSave: (String) -> Unit, onClose: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(maxLength) },
                label = { Text("${maxLength}자까지") },
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(name); onClose() }, enabled = name.isNotBlank() && name.trim() != current) { Text("바꾸기") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("취소") } },
    )
}
