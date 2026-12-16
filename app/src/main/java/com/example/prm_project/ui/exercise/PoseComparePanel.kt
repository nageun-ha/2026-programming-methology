package com.example.prm_project.ui.exercise

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.prm_project.judge.boneDirections
import com.example.prm_project.model.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow

/** 범례가 보이는 시간과 흐려지는 시간(ms). */
private const val LEGEND_SHOW_MS = 2_500L
private const val LEGEND_FADE_MS = 800

/**
 * 모범 자세 위에 내 자세를 겹쳐 그려 보면서 맞출 수 있게 한다.
 *
 * - 두 쪽 모두 채보 카드와 같은 표준 비율 막대 사람으로 그린다. 판정이 비교하는 것은 뼈 방향이라 같은 꼴이어야 바로 비교된다.
 * - 내 자세는 DETECTED 프레임에서 잰 뼈 방향이다. 감지가 끊기면 마지막 자세를 흐리게 남긴다.
 * - [targetNow]가 false면(준비·휴식 중) [targetBones]를 다음 자세로 흐리게 보여 준다.
 */
@Composable
fun PoseComparePanel(frames: Flow<PoseFrame>, targetBones: Map<Bone, Float>?, targetNow: Boolean, modifier: Modifier = Modifier) {
    val frame by frames.collectAsStateWithLifecycle(initialValue = null)
    var userBones by remember { mutableStateOf<Map<Bone, Float>?>(null) }
    val detected = frame?.detection == DetectionState.DETECTED
    LaunchedEffect(frame) { frame?.takeIf { detected }?.let { userBones = boneDirections(it) } }
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    val border = if (targetNow) colors.primary else colors.outline
    Box(modifier.padding(horizontal = 12.dp, vertical = 8.dp).background(colors.surfaceContainerHighest, shape).border(1.5.dp, border, shape)) {
        // 모범(굵게) 위에 내 자세(가늘게)를 같은 엉덩이 기준으로 겹친다. 투명도는 그림 전체에 한 번만 준다.
        targetBones?.let { Stick(it, colors.onSurface, 0.8f, if (targetNow) 1f else 0.4f) }
        userBones?.let { Stick(it, USER_STICK, 0.4f, if (detected) 1f else 0.35f) }
        val legend = (if (targetNow) "■ 모범" else "■ 다음 자세") + "   ● 나" + (if (userBones == null) " (찾는 중)" else "")
        // 범례는 운동 화면에 들어올 때 잠깐 보이고 흐려지며 사라진다(자세가 바뀔 때마다 다시 뜨면 산만하다)
        val legendAlpha = remember { Animatable(1f) }
        LaunchedEffect(Unit) {
            delay(LEGEND_SHOW_MS)
            legendAlpha.animateTo(0f, tween(LEGEND_FADE_MS))
        }
        if (legendAlpha.value > 0f) {
            Text(
                legend,
                Modifier.align(Alignment.BottomStart).padding(10.dp).alpha(legendAlpha.value),
                colors.onSurfaceVariant,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

@Composable
private fun BoxScope.Stick(bones: Map<Bone, Float>, color: Color, thickness: Float, alpha: Float) {
    Canvas(Modifier.align(Alignment.Center).fillMaxHeight().aspectRatio(1f).padding(8.dp).alpha(alpha)) {
        drawPoseStick(bones, Offset.Zero, Size(size.minDimension, size.minDimension), color, thickness)
    }
}

/** 모범 칸에 보여 줄 자세와, 그것이 지금 판정하는 자세인지(아니면 준비·휴식 뒤 다음 자세). 종료했거나 남은 자세가 없으면 null이다. */
internal fun comparePose(chart: Chart, state: ExerciseState): Pair<String, Boolean>? {
    if (state.phase == ExercisePhase.FINISHED) return null
    val pose = chart.items.drop(state.chartIndex).firstNotNullOfOrNull { it as? ChartItem.Pose } ?: return null
    return pose.poseId to (state.phase == ExercisePhase.PLAYING && chart.items.getOrNull(state.chartIndex) is ChartItem.Pose)
}

private val USER_STICK = Color(0xFF00C853)
