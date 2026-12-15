package com.example.prm_project.ui.battle

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.prm_project.battle.OpponentPose
import com.example.prm_project.battle.SharedPose
import com.example.prm_project.pose.FakePoseSource
import com.example.prm_project.pose.FitCenter
import com.example.prm_project.pose.drawSkeleton
import com.example.prm_project.ui.theme.Prm_projectTheme
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/**
 * 상대 자세를 그리는 작은 창. 손으로 끌어 옮길 수 있고, 화면 밖으로는 나가지 않는다.
 *
 * - 처음에는 오른쪽 위, 운동 화면의 진행 막대 아래에 놓인다. 위치는 화면을 돌려도 유지되고, 새 대결 화면에서는 처음 위치로 돌아간다.
 * - 새 자세가 [STALE_MS] 넘게 오지 않으면 마지막 자세를 흐리게 그린다(상대가 끝냈거나 연결이 늦을 때).
 *
 * [modifier]는 창이 움직일 수 있는 영역이다.
 */
@Composable
fun OpponentPoseWindow(pose: OpponentPose, label: String, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val margin = with(density) { 8.dp.toPx() }
        // 운동 화면 맨 위의 진행 막대와 종료 버튼을 가리지 않는 높이에서 시작한다.
        val startY = with(density) { 88.dp.toPx() }
        val windowWidth = maxWidth / 3
        val windowHeight = windowWidth * 4 / 3
        val maxX = with(density) { (maxWidth - windowWidth).toPx() }.coerceAtLeast(0f)
        val maxY = with(density) { (maxHeight - windowHeight).toPx() }.coerceAtLeast(0f)
        // 음수면 아직 옮기지 않은 것이다. 처음 위치는 영역 크기에 따라 정한다.
        var savedX by rememberSaveable { mutableFloatStateOf(-1f) }
        var savedY by rememberSaveable { mutableFloatStateOf(-1f) }
        val x = (if (savedX < 0f) maxX - margin else savedX).coerceIn(0f, maxX)
        val y = (if (savedY < 0f) startY else savedY).coerceIn(0f, maxY)

        Box(
            Modifier
                .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
                .size(windowWidth, windowHeight)
                .clip(WINDOW_SHAPE)
                .background(Color.Black.copy(alpha = 0.7f))
                .border(1.dp, Color.White.copy(alpha = 0.4f), WINDOW_SHAPE)
                .pointerInput(maxX, maxY) {
                    detectDragGestures { change, drag ->
                        change.consume()
                        savedX = ((if (savedX < 0f) x else savedX) + drag.x).coerceIn(0f, maxX)
                        savedY = ((if (savedY < 0f) y else savedY) + drag.y).coerceIn(0f, maxY)
                    }
                },
        ) {
            PoseContent(pose, Modifier.fillMaxSize())
            Text(
                label,
                color = Color.White,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.align(Alignment.TopStart).padding(6.dp),
            )
        }
    }
}

@Composable
private fun PoseContent(pose: OpponentPose, modifier: Modifier) {
    when (pose) {
        OpponentPose.Waiting -> Message("상대 자세를\n기다리는 중", modifier)
        OpponentPose.NotShared -> Message("자세 공유\n안 함", modifier)
        is OpponentPose.Shown -> {
            var stale by remember { mutableStateOf(false) }
            LaunchedEffect(pose) {
                stale = false
                delay(STALE_MS)
                stale = true
            }
            SharedSkeleton(pose.pose, modifier.alpha(if (stale) 0.35f else 1f))
        }
    }
}

@Composable
private fun SharedSkeleton(pose: SharedPose, modifier: Modifier) {
    Canvas(modifier.padding(4.dp)) {
        val fit = FitCenter(pose.imageWidth, pose.imageHeight, size.width, size.height)
        drawSkeleton(pose.points.mapValues { (_, it) -> fit.toView(it.x, it.y) }, OPPONENT_COLOR, strokeDp = 3f)
    }
}

@Composable
private fun Message(text: String, modifier: Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Text(text, color = Color.White, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
    }
}

private const val STALE_MS = 1000L
private val WINDOW_SHAPE = RoundedCornerShape(12.dp)
private val OPPONENT_COLOR = Color(0xFFFFB300)

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun OpponentPoseWindowPreview() = Prm_projectTheme {
    OpponentPoseWindow(OpponentPose.Shown(SharedPose.from(FakePoseSource().frameAt(2500)), 1), "상대", Modifier.fillMaxSize())
}

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun OpponentPoseWaitingPreview() = Prm_projectTheme {
    OpponentPoseWindow(OpponentPose.NotShared, "상대", Modifier.fillMaxSize())
}
