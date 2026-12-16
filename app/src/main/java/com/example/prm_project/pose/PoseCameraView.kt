package com.example.prm_project.pose

import androidx.camera.core.ImageAnalysis
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.prm_project.judge.boneDirections
import com.example.prm_project.judge.GuidePoseBuilder
import com.example.prm_project.model.Bone
import com.example.prm_project.model.DetectionState
import com.example.prm_project.model.Joint
import com.example.prm_project.model.PoseFrame
import kotlinx.coroutines.flow.Flow

/**
 * 전면 카메라 미리보기 위에 [frames]의 스켈레톤을 겹쳐 그린다. ③은 이 Composable을 배치만 한다.
 *
 * 감지 상태가 DETECTED가 아니면 스켈레톤을 흐리게 그린다. 관절이 없으면 아무것도 그리지 않는다.
 * 실제 카메라는 [CameraPoseSource.analyzer]를 [analyzer]로 넘긴다. [FakePoseSource]면 넘기지 않는다.
 *
 * [guideDirections](목표 자세의 뼈 방향, #37)가 있으면 프레임마다 사용자 체형에 맞춘 가이드를 계산해 사용자 스켈레톤 아래에
 * 흰색으로 그린다. 같은 프레임에서 계산하므로 두 스켈레톤이 어긋난 프레임에 맞춰지지 않는다.
 *
 * - [guideDirections]가 null이면 가이드를 숨긴다. 휴식·카운트다운처럼 판정하지 않는 동안 ②가 null을 넘긴다.
 * - 가이드는 DETECTED 프레임에서만 계산하고 그린다. 놓친 관절은 직전에 잰 뼈 길이로 대신한다([GuidePoseBuilder], #85).
 * - [GuidePoseBuilder]는 이 Composable마다 하나를 쓰고, [guideDirections]가 null인 동안에도 버리지 않는다.
 */
@Composable
fun PoseCameraView(
    frames: Flow<PoseFrame>,
    modifier: Modifier = Modifier,
    analyzer: ImageAnalysis.Analyzer? = null,
    guideDirections: Map<Bone, Float>? = null,
) {
    val frame by frames.collectAsStateWithLifecycle(initialValue = null)
    val builder = remember { GuidePoseBuilder() }
    Box(modifier) {
        CameraPreview(Modifier.fillMaxSize(), analyzer)
        frame?.let { SkeletonOverlay(it, guideDirections, builder, Modifier.fillMaxSize()) }
    }
}

@Composable
internal fun SkeletonOverlay(
    frame: PoseFrame,
    guideDirections: Map<Bone, Float>?,
    builder: GuidePoseBuilder,
    modifier: Modifier,
) {
    // 감지가 끊긴 프레임의 좌표가 builder 기억에 들어가지 않게 DETECTED일 때만 계산한다. 같은 프레임을 다시 그릴 때는 다시 계산하지 않는다.
    val guide = remember(frame, guideDirections) {
        guideDirections?.takeIf { frame.detection == DetectionState.DETECTED }?.let { builder.build(it, frame) }
    }
    Canvas(modifier) {
        val fit = FitCenter(frame.imageWidth, frame.imageHeight, size.width, size.height)
        if (guide != null) {
            val topLeft = fit.toView(0f, 0f)
            val bottomRight = fit.toView(1f, 1f)
            // 가이드는 화면 밖 값도 자르지 않으므로 영상 영역 밖(여백)에는 그리지 않는다
            clipRect(topLeft.x, topLeft.y, bottomRight.x, bottomRight.y) {
                val points = guide.points.mapValues { (_, it) -> fit.toView(it.x, it.y) }
                drawSkeleton(points, GUIDE_COLOR, strokeDp = 6f)
            }
        }
        val points = frame.landmarks.mapValues { (_, it) -> fit.toView(it.x, it.y) }
        val alpha = if (frame.detection == DetectionState.DETECTED) 1f else 0.3f
        drawSkeleton(points, USER_COLOR.copy(alpha = alpha))
        // 추정 발목: 무릎에서 이어 흐리게 그린다. 영상 아래 바깥으로 나가면 영상 영역에서 자른다.
        if (frame.estimated.isNotEmpty()) {
            val topLeft = fit.toView(0f, 0f)
            val bottomRight = fit.toView(1f, 1f)
            clipRect(topLeft.x, topLeft.y, bottomRight.x, bottomRight.y) {
                val legs = points.filterKeys { it == Joint.LEFT_KNEE || it == Joint.RIGHT_KNEE } + frame.estimated.mapValues { (_, it) -> fit.toView(it.x, it.y) }
                drawSkeleton(legs, USER_COLOR.copy(alpha = alpha * ESTIMATED_ALPHA))
            }
        }
    }
}

/** 관절 점과 뼈대 선을 그린다. 두 끝 관절이 모두 있는 뼈만 그린다. 가이드 스켈레톤(#38)은 색과 굵기를 바꿔 쓴다. */
internal fun DrawScope.drawSkeleton(points: Map<Joint, Offset>, color: Color, strokeDp: Float = 4f) {
    val stroke = strokeDp.dp.toPx()
    for ((a, b) in BONES) {
        val start = points[a] ?: continue
        val end = points[b] ?: continue
        drawLine(color, start, end, strokeWidth = stroke)
    }
    points.values.forEach { drawCircle(color, radius = stroke * 1.5f, center = it) }
}

private val USER_COLOR = Color(0xFF00E676)
private val GUIDE_COLOR = Color.White.copy(alpha = 0.6f)
private const val ESTIMATED_ALPHA = 0.45f

internal val BONES = listOf(
    Joint.LEFT_SHOULDER to Joint.RIGHT_SHOULDER,
    Joint.LEFT_SHOULDER to Joint.LEFT_ELBOW, Joint.LEFT_ELBOW to Joint.LEFT_WRIST,
    Joint.RIGHT_SHOULDER to Joint.RIGHT_ELBOW, Joint.RIGHT_ELBOW to Joint.RIGHT_WRIST,
    Joint.LEFT_SHOULDER to Joint.LEFT_HIP, Joint.RIGHT_SHOULDER to Joint.RIGHT_HIP,
    Joint.LEFT_HIP to Joint.RIGHT_HIP,
    Joint.LEFT_HIP to Joint.LEFT_KNEE, Joint.LEFT_KNEE to Joint.LEFT_ANKLE,
    Joint.RIGHT_HIP to Joint.RIGHT_KNEE, Joint.RIGHT_KNEE to Joint.RIGHT_ANKLE,
)

/** 반분할 칸(가로로 넓음)에서 여백과 스켈레톤 위치를 확인하는 미리보기. 카메라 대신 회색 배경이다. */
@Preview(widthDp = 360, heightDp = 400)
@Composable
private fun SkeletonPreview() {
    Box(Modifier.size(360.dp, 400.dp).background(Color.DarkGray)) {
        SkeletonOverlay(FakePoseSource().frameAt(2500), null, GuidePoseBuilder(), Modifier.fillMaxSize()) // 오른손 들기
    }
}

/** 오른손 들기 위에 서 있기 자세 가이드를 겹친 미리보기. 몸통·다리는 겹치고 오른팔만 어긋나 보인다. */
@Preview(widthDp = 360, heightDp = 400)
@Composable
private fun GuidePreview() {
    val standing = boneDirections(FakePoseSource().frameAt(0))
    Box(Modifier.size(360.dp, 400.dp).background(Color.DarkGray)) {
        SkeletonOverlay(FakePoseSource().frameAt(2500), standing, GuidePoseBuilder(), Modifier.fillMaxSize())
    }
}
