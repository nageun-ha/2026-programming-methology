package com.example.prm_project.ui.battle

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.prm_project.R
import com.example.prm_project.battle.BattlePhase
import com.example.prm_project.battle.BattleState
import com.example.prm_project.battle.MatchOutcome
import com.example.prm_project.battle.RoomNames
import androidx.compose.foundation.layout.size
import com.example.prm_project.ui.theme.Prm_projectTheme

/** 대결 시작 화면. AI 대결, 방 만들기, 방 들어가기를 고른다. */
@Composable
fun BattleLobby(
    startEnabled: Boolean,
    onAiMatch: () -> Unit,
    onCreateRoom: () -> Unit,
    onJoinRoom: () -> Unit,
    onHome: () -> Unit,
    showDebug: Boolean,
    useFakeExercise: Boolean,
    onUseFakeExercise: (Boolean) -> Unit,
    gradeOrder: FakeGradeOrder,
    onGradeOrder: (FakeGradeOrder) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("대결하기", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.weight(1f))
        // 친구와 하는 대결이 주 기능이라 방 만들기·들어가기를 같은 크기로 크게 둔다
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            val roomActions = listOf(
                Triple("방 만들기", R.drawable.ic_door_add, onCreateRoom),
                Triple("방 들어가기", R.drawable.ic_door_enter, onJoinRoom),
            )
            roomActions.forEach { (label, iconRes, onClick) ->
                Button(
                    onClick = onClick,
                    enabled = startEnabled,
                    modifier = Modifier.weight(1f).aspectRatio(1f),
                    shape = RoundedCornerShape(24.dp),
                    contentPadding = PaddingValues(12.dp),
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(painterResource(iconRes), contentDescription = null, modifier = Modifier.size(40.dp))
                        Text(
                            text = label,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
        OutlinedButton(
            onClick = onAiMatch,
            enabled = startEnabled,
            modifier = Modifier.fillMaxWidth().height(56.dp),
            // M3 기본 테두리(outlineVariant)는 어두운 배경에서 보이지 않아 밝은 테두리를 직접 준다
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        ) {
            Icon(painterResource(R.drawable.ic_robot), contentDescription = null, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(8.dp))
            Text("AI와 대결", style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.weight(1f))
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

/** 방장이 상대를 기다리는 화면. 방 이름과 비밀번호를 상대에게 알려 준다. */
@Composable
fun RoomWaitingScreen(name: String, password: String, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("방 이름", style = MaterialTheme.typography.titleMedium)
        Text(name, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Black)
        Text("비밀번호 $password", style = MaterialTheme.typography.titleLarge)
        Text("상대가 방 이름과 비밀번호를 입력하면 시작해요", style = MaterialTheme.typography.bodyMedium)
        CircularProgressIndicator()
        OutlinedButton(
            onClick = onCancel,
            modifier = Modifier.size(136.dp),
            shape = RoundedCornerShape(24.dp),
            contentPadding = PaddingValues(12.dp),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(painterResource(R.drawable.ic_door_exit), contentDescription = null, modifier = Modifier.size(34.dp))
                Text("방 나가기", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
    }
}

/** 방 이름과 비밀번호를 입력하는 화면. 방 만들기와 방 들어가기가 같이 쓴다. */
@Composable
fun RoomFormScreen(
    title: String,
    submitLabel: String,
    name: String,
    onNameChange: (String) -> Unit,
    password: String,
    onPasswordChange: (String) -> Unit,
    busy: Boolean,
    error: String?,
    onSubmit: () -> Unit,
    onCancel: () -> Unit,
    sharePose: Boolean,
    onSharePoseChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(title, style = MaterialTheme.typography.headlineSmall)
        OutlinedTextField(
            value = name,
            onValueChange = { onNameChange(it.take(RoomNames.NAME_MAX)) },
            label = { Text("방 이름 (한글·영문·숫자 2~12자)") },
            singleLine = true,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = password,
            onValueChange = { value -> onPasswordChange(value.filter { it in '0'..'9' }.take(RoomNames.PASSWORD_LENGTH)) },
            label = { Text("비밀번호 (숫자 4자리)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            singleLine = true,
            enabled = !busy,
            isError = error != null,
            supportingText = error?.let { { Text(it) } },
            modifier = Modifier.fillMaxWidth(),
        )
        // 줄 전체를 눌러도 바뀌게 해 스위치를 정확히 누르지 않아도 된다.
        Row(
            Modifier
                .fillMaxWidth()
                .toggleable(sharePose, enabled = !busy, role = Role.Switch, onValueChange = onSharePoseChange),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("내 자세 보내기", style = MaterialTheme.typography.titleSmall)
                Text(
                    "대결 중 내 관절 위치가 상대에게 보여요. 카메라 영상은 보내지 않아요.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = sharePose, onCheckedChange = null, enabled = !busy)
        }
        Button(
            onClick = onSubmit,
            enabled = !busy && RoomNames.isValidName(name) && RoomNames.isValidPassword(password),
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text(submitLabel)
        }
        TextButton(onClick = onCancel, enabled = !busy) { Text("취소") }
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

@Preview(name = "Lobby Dark", widthDp = 360, heightDp = 640, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun BattleLobbyPreview() = Prm_projectTheme(darkTheme = true) {
    Surface {
        BattleLobby(true, {}, {}, {}, {}, showDebug = true, useFakeExercise = false, onUseFakeExercise = {}, FakeGradeOrder.entries.first(), {})
    }
}

@Preview(name = "Waiting Dark", widthDp = 360, heightDp = 640, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun RoomWaitingPreview() = Prm_projectTheme(darkTheme = true) {
    Surface { RoomWaitingScreen("우리반", "4839", {}) }
}

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun RoomFormPreview() = Prm_projectTheme {
    RoomFormScreen(
        "방 들어가기", "입장", "우리반", {}, "4839", {}, busy = false, error = "비밀번호가 틀렸어요.", {}, {},
        sharePose = true, onSharePoseChange = {},
    )
}
