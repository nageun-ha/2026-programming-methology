package com.example.prm_project.ui.battle

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.prm_project.battle.BattlePhase
import com.example.prm_project.battle.BattleState
import com.example.prm_project.battle.MatchOutcome
import com.example.prm_project.ui.theme.Prm_projectTheme

/** 대결 시작 화면. 온라인 대결은 Firebase 연결 전까지 막아 둔다. */
@Composable
fun BattleLobby(
    startEnabled: Boolean,
    onAiMatch: () -> Unit,
    onHome: () -> Unit,
    showDebug: Boolean,
    useFakeExercise: Boolean,
    onUseFakeExercise: (Boolean) -> Unit,
    gradeOrder: FakeGradeOrder,
    onGradeOrder: (FakeGradeOrder) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("대결하기", style = MaterialTheme.typography.headlineMedium)
        Button(onClick = onAiMatch, enabled = startEnabled, modifier = Modifier.fillMaxWidth()) { Text("AI 대결") }
        OutlinedButton(onClick = {}, enabled = false, modifier = Modifier.fillMaxWidth()) { Text("방 만들기 (준비 중)") }
        OutlinedButton(onClick = {}, enabled = false, modifier = Modifier.fillMaxWidth()) { Text("코드 입력 (준비 중)") }
        if (showDebug) {
            Text("디버그", style = MaterialTheme.typography.titleSmall)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Switch(checked = useFakeExercise, onCheckedChange = onUseFakeExercise)
                Text("가짜 운동 (카메라 없이)")
            }
            if (useFakeExercise) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FakeGradeOrder.entries.forEach { order ->
                    FilterChip(selected = order == gradeOrder, onClick = { onGradeOrder(order) }, label = { Text(order.label) })
                }
            }
        }
        TextButton(onClick = onHome) { Text("홈") }
    }
}

/** 운동 중 채보 영역 아래에 겹쳐 그리는 점수판. */
@Composable
fun BattleHud(state: BattleState, opponentName: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxWidth()
            .padding(12.dp)
            .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (state.connectionLost) Text("연결 확인 중", color = Color(0xFFFFC857), fontWeight = FontWeight.Bold)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            ScoreLabel("나", state.myScore, state.myCombo)
            ScoreLabel(opponentName, state.opponentScore, state.opponentCombo)
        }
    }
}

@Composable
private fun ScoreLabel(name: String, score: Int, combo: Int) {
    Column {
        Text("$name  $score", color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(if (combo > 0) "$combo COMBO" else " ", color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelMedium)
    }
}

/** 내 운동이 끝나고 결과를 기다리는 화면. */
@Composable
fun BattleWaiting(
    state: BattleState,
    opponentName: String,
    saving: Boolean,
    saveFailed: Boolean,
    onRetrySave: () -> Unit,
    onLeave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator()
        Text(
            if (state.connectionLost) "연결 확인 중" else "상대를 기다리는 중",
            style = MaterialTheme.typography.titleLarge,
        )
        Text("나 ${state.myScore}  :  ${state.opponentScore} $opponentName", style = MaterialTheme.typography.titleMedium)
        SaveStatus(saving, saveFailed, onRetrySave)
        TextButton(onClick = onLeave) { Text("나가기") }
    }
}

/** 승패 화면. 기록 저장 결과와 상관없이 보여 준다. */
@Composable
fun BattleResult(
    state: BattleState,
    opponentName: String,
    saving: Boolean,
    saveFailed: Boolean,
    onRetrySave: () -> Unit,
    rematchEnabled: Boolean,
    onRematch: () -> Unit,
    onHome: () -> Unit,
    showDebug: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(resultTitle(state), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Black)
        Text("나 ${state.myScore}  :  ${state.opponentScore} $opponentName", style = MaterialTheme.typography.titleLarge)
        SaveStatus(saving, saveFailed, onRetrySave)
        if (showDebug) Text(
            "인식 실패 ${state.recognitionFailCount}회 / 판정 ${state.judgedCount}회",
            style = MaterialTheme.typography.bodySmall,
        )
        Button(onClick = onRematch, enabled = rematchEnabled) { Text("다시 대결") }
        TextButton(onClick = onHome) { Text("홈") }
    }
}

internal fun resultTitle(state: BattleState): String = when {
    state.phase == BattlePhase.UNCONFIRMED -> "결과를 확인할 수 없음"
    else -> when (state.outcome) {
        MatchOutcome.WIN -> "승리"
        MatchOutcome.LOSE -> "패배"
        MatchOutcome.DRAW -> "무승부"
        MatchOutcome.VOID, null -> "경기 무효"
    }
}

@Composable
private fun SaveStatus(saving: Boolean, saveFailed: Boolean, onRetrySave: () -> Unit) {
    when {
        saving -> Text("운동 기록 저장 중", style = MaterialTheme.typography.bodyMedium)
        saveFailed -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("운동 기록을 저장하지 못했어요", style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = onRetrySave) { Text("다시 저장") }
        }
    }
}

/** 방장이 상대를 기다리는 화면. Firebase 연결(3단계)에서 쓴다. */
@Composable
fun RoomWaitingScreen(code: String, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("방 코드", style = MaterialTheme.typography.titleMedium)
        Text(code, style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Black)
        Text("상대가 코드를 입력하면 시작해요", style = MaterialTheme.typography.bodyMedium)
        CircularProgressIndicator()
        TextButton(onClick = onCancel) { Text("나가기") }
    }
}

/** 방 코드를 입력하는 화면. Firebase 연결(3단계)에서 쓴다. */
@Composable
fun CodeEntryScreen(
    code: String,
    onCodeChange: (String) -> Unit,
    onJoin: () -> Unit,
    onCancel: () -> Unit,
    error: String? = null,
    modifier: Modifier = Modifier,
) {
    Column(modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("방 코드 입력", style = MaterialTheme.typography.headlineSmall)
        OutlinedTextField(
            value = code,
            onValueChange = { value -> onCodeChange(value.filter(Char::isDigit).take(6)) },
            label = { Text("6자리 숫자") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            singleLine = true,
            isError = error != null,
            supportingText = error?.let { { Text(it) } },
            modifier = Modifier.fillMaxWidth(),
        )
        Button(onClick = onJoin, enabled = code.length == 6, modifier = Modifier.fillMaxWidth()) { Text("입장") }
        TextButton(onClick = onCancel) { Text("취소") }
    }
}

private val PreviewState = BattleState(
    phase = BattlePhase.DECIDED,
    myScore = 86,
    myCombo = 12,
    opponentScore = 74,
    opponentCombo = 3,
    outcome = MatchOutcome.WIN,
    recognitionFailCount = 2,
    judgedCount = 30,
)

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun BattleResultPreview() = Prm_projectTheme {
    BattleResult(PreviewState, "AI", saving = false, saveFailed = true, {}, true, {}, {}, showDebug = true)
}

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun BattleWaitingPreview() = Prm_projectTheme {
    BattleWaiting(PreviewState.copy(phase = BattlePhase.WAITING_RESULT, connectionLost = true), "AI", true, false, {}, {})
}

@Preview(widthDp = 360, heightDp = 200)
@Composable
private fun BattleHudPreview() = Prm_projectTheme { BattleHud(PreviewState.copy(connectionLost = true), "AI") }

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun RoomWaitingPreview() = Prm_projectTheme { RoomWaitingScreen("483920", {}) }

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun CodeEntryPreview() = Prm_projectTheme { CodeEntryScreen("4839", {}, {}, {}, error = "없는 방이에요") }
