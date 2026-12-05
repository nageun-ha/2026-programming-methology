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

/** 준비 중 사용자가 취할 동작을 안내한다. */
internal fun framingMessage(hint: FramingHint): String = when (hint) {
    FramingHint.OK -> "자세를 유지해 주세요"
    FramingHint.MOVE_LEFT -> "왼쪽으로 조금 이동해 주세요"
    FramingHint.MOVE_RIGHT -> "오른쪽으로 조금 이동해 주세요"
    FramingHint.STEP_BACK -> "전신이 나오도록 뒤로 가 주세요"
    FramingHint.COME_CLOSER -> "카메라에 조금 더 가까이 와 주세요"
    FramingHint.NOT_VISIBLE -> "카메라 앞에 전신이 보이게 서 주세요"
    FramingHint.LOW_LIGHT -> "주변이 어둡거나 가려져 있어요"
}

/** 정상 프레이밍일 때만 준비 시간에서 경과 시간을 차감한다. */
internal fun advanceReadyMs(remainingMs: Long, deltaMs: Long, hint: FramingHint): Long =
    if (hint == FramingHint.OK) (remainingMs - deltaMs.coerceAtLeast(0L)).coerceAtLeast(0L)
    else remainingMs.coerceAtLeast(0L)

/** 남은 준비 시간을 화면에 표시할 초 단위로 올림한다. */
internal fun readyDisplaySeconds(remainingMs: Long): Int =
    if (remainingMs <= 0L) 0 else ((remainingMs + 999L) / 1_000L).toInt()

/** 카메라 위에 준비 카운트다운과 프레이밍 안내를 표시한다. */
@Composable
internal fun ReadyOverlay(remainingMs: Long, hint: FramingHint, modifier: Modifier = Modifier) {
    val seconds = readyDisplaySeconds(remainingMs)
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
                text = framingMessage(hint),
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
        }
    }
}
