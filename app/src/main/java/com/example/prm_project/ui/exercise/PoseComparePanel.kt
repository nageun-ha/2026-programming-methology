package com.example.prm_project.ui.exercise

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
import kotlinx.coroutines.flow.Flow

/**
 * 채보 영역 아래에 내 자세(왼쪽)와 모범 자세(오른쪽)를 나란히 그려 보면서 맞출 수 있게 한다.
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
    Row(modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
        CompareCard("나", colors.outline, userBones, USER_STICK, 0.55f, if (detected) 1f else 0.35f, "자세를 찾는 중")
        CompareCard(
            if (targetNow) "모범" else "다음 자세", if (targetNow) colors.primary else colors.outline,
            targetBones, colors.onSurface, 0.8f, if (targetNow) 1f else 0.45f, "끝",
        )
    }
}

/** 이름표가 붙은 카드에 [bones]를 막대 사람으로 그린다. 없으면 [empty] 문구를 보여 준다. */
@Composable
private fun RowScope.CompareCard(
    label: String, border: Color, bones: Map<Bone, Float>?, color: Color, thickness: Float, alpha: Float, empty: String,
) {
    val shape = RoundedCornerShape(12.dp)
    val tone = MaterialTheme.colorScheme.onSurfaceVariant
    Box(Modifier.weight(1f).fillMaxHeight().background(MaterialTheme.colorScheme.surfaceVariant, shape).border(1.5.dp, border, shape)) {
        if (bones == null) {
            Text(empty, Modifier.align(Alignment.Center), tone, style = MaterialTheme.typography.bodySmall)
        } else {
            // 겹치는 선이 진해지지 않게 투명도는 그림 전체에 한 번만 준다.
            Canvas(Modifier.align(Alignment.Center).fillMaxHeight().aspectRatio(1f).padding(6.dp).alpha(alpha)) {
                drawPoseStick(bones, Offset.Zero, Size(size.minDimension, size.minDimension), color, thickness)
            }
        }
        Text(label, Modifier.align(Alignment.TopStart).padding(8.dp), tone, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
    }
}

/** 모범 칸에 보여 줄 자세와, 그것이 지금 판정하는 자세인지(아니면 준비·휴식 뒤 다음 자세). 종료했거나 남은 자세가 없으면 null이다. */
internal fun comparePose(chart: Chart, state: ExerciseState): Pair<String, Boolean>? {
    if (state.phase == ExercisePhase.FINISHED) return null
    val pose = chart.items.drop(state.chartIndex).firstNotNullOfOrNull { it as? ChartItem.Pose } ?: return null
    return pose.poseId to (state.phase == ExercisePhase.PLAYING && chart.items.getOrNull(state.chartIndex) is ChartItem.Pose)
}

private val USER_STICK = Color(0xFF00C853)
