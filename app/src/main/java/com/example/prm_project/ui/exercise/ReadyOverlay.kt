package com.example.prm_project.ui.exercise

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.prm_project.judge.FramingHint

internal const val DEFAULT_READY_MS = 3_000L

internal fun framingMessage(hint: FramingHint): String = when (hint) {
    FramingHint.OK -> "자세를 유지해 주세요"
    FramingHint.MOVE_LEFT -> "왼쪽으로 조금 이동해 주세요"
    FramingHint.MOVE_RIGHT -> "오른쪽으로 조금 이동해 주세요"
    FramingHint.STEP_BACK -> "무릎까지 나오도록 뒤로 가 주세요"
    FramingHint.COME_CLOSER -> "카메라에 조금 더 가까이 와 주세요"
    FramingHint.NOT_VISIBLE -> "카메라 앞에 무릎까지 보이게 서 주세요"
    FramingHint.LOW_LIGHT -> "주변이 어둡거나 가려져 있어요"
}

/** 한 프레임에서 줄일 수 있는 최대 시간. 백그라운드 복귀 직후 첫 프레임의 큰 간격이 카운트다운을 건너뛰지 않게 한다. */
internal const val MAX_READY_FRAME_MS = 500L

internal fun advanceReadyMs(remainingMs: Long, deltaMs: Long, hint: FramingHint): Long =
    if (hint == FramingHint.OK) (remainingMs - deltaMs.coerceIn(0L, MAX_READY_FRAME_MS)).coerceAtLeast(0L)
    else remainingMs.coerceAtLeast(0L)

internal fun readyDisplaySeconds(remainingMs: Long): Int =
    if (remainingMs <= 0L) 0 else ((remainingMs + 999L) / 1_000L).toInt()

/** [message]가 있으면 카운트다운 숫자와 자세 안내 대신 그 문구만 보여 준다. */
@Composable
internal fun ReadyOverlay(remainingMs: Long, hint: FramingHint, modifier: Modifier = Modifier, message: String? = null) {
    val seconds = if (message != null) 0 else readyDisplaySeconds(remainingMs)
    val countColor = if (hint == FramingHint.OK) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.5f)
    Box(
        modifier = modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 24.dp)
                .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (seconds > 0) {
                Text("$seconds", color = countColor, style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Black)
            }
            Text(
                text = message ?: framingMessage(hint),
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
        }
    }
}