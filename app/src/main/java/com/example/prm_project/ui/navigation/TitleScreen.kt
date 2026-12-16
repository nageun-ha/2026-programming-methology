package com.example.prm_project.ui.navigation

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.prm_project.BuildConfig
import com.example.prm_project.R
import com.example.prm_project.ui.theme.WarningRed

/** 시작 버튼을 누른 뒤 링이 퍼지는 시간(ms). 누름 피드백이라 짧게 둔다. */
private const val START_RING_MS = 450

/**
 * 타이틀 화면(와이어프레임 #8 시안): 동심원 링 + 포즈 아이콘, 이름, Tap to Start.
 * 누르면 링 두 겹이 퍼지며 사라진 뒤 [onStart]를 부른다. 시작은 되돌릴 수 없는 동작이 아니라 길게 누르기 대신 탭이다.
 */
@Composable
fun TitleScreen(onStart: () -> Unit, modifier: Modifier = Modifier) {
    val lime = MaterialTheme.colorScheme.primary
    val ring = remember { Animatable(0f) }
    var launching by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.96f else 1f, label = "tapScale")
    LaunchedEffect(launching) {
        if (!launching) return@LaunchedEffect
        ring.animateTo(1f, tween(START_RING_MS, easing = FastOutSlowInEasing))
        onStart()
    }
    Column(
        modifier.fillMaxSize().padding(horizontal = 32.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.weight(1f))
        Box(Modifier.size(260.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val p = ring.value
                // 누른 뒤에는 링이 바깥으로 커지며 옅어진다
                val grow = 1f + 0.35f * p
                val alpha = 1f - p
                ring(lime, radius = size.minDimension / 2 * 0.86f * grow, sweep = 300f, alpha = alpha)
                ring(WarningRed, radius = size.minDimension / 2 * 0.62f * grow, sweep = 250f, alpha = alpha)
            }
            Icon(
                painterResource(R.drawable.ic_title_pose),
                contentDescription = null,
                modifier = Modifier.size(72.dp),
                tint = Color.White,
            )
        }
        Spacer(Modifier.height(32.dp))
        Text("Pose Beat", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
        Text(
            "Move on the beat",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.weight(1f))
        Button(
            onClick = { if (!launching) launching = true },
            modifier = Modifier.fillMaxWidth().height(56.dp).graphicsLayer { scaleX = scale; scaleY = scale },
            interactionSource = interaction,
        ) { Text("Tap to Start", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        Text(
            "v${BuildConfig.VERSION_NAME}",
            Modifier.padding(top = 12.dp),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 옅은 바탕 원 위에 [sweep]도만큼 진한 호를 12시 방향부터 그린다(Activity 링 모양). */
private fun DrawScope.ring(color: Color, radius: Float, sweep: Float, alpha: Float) {
    val stroke = 22.dp.toPx()
    drawCircle(color.copy(alpha = 0.3f * alpha), radius = radius, style = Stroke(stroke))
    drawArc(
        color.copy(alpha = alpha),
        startAngle = -90f,
        sweepAngle = sweep,
        useCenter = false,
        topLeft = center.copy(x = center.x - radius, y = center.y - radius),
        size = androidx.compose.ui.geometry.Size(radius * 2, radius * 2),
        style = Stroke(stroke, cap = StrokeCap.Round),
    )
}
