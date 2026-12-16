package com.example.prm_project.ui.exercise

import android.os.SystemClock
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.example.prm_project.judge.TARGET_POSES
import com.example.prm_project.model.*
import kotlin.math.*

internal data class LaneSegment(
    val startBeat: Int,
    val endBeat: Int,
    val poses: List<String>,
    val isRest: Boolean = poses.isEmpty(),
)

/** 현재 휴식 구간의 경과 박자와 전체 박자를 나타낸다. */
internal data class RestStatus(val elapsedBeats: Int, val totalBeats: Int) {
    val remainingBeats: Int get() = (totalBeats - elapsedBeats).coerceAtLeast(0)

    /** 점을 [shown]개로 줄여 그릴 때 채울 점 수. 마지막 휴식 박자에서 모두 찬다. */
    fun filledDots(shown: Int): Int =
        if (totalBeats <= 0) 0 else ((elapsedBeats + 1) * shown + totalBeats - 1) / totalBeats
}

/** 묶어 둔 채보에서 현재 박자가 속한 휴식 구간을 찾는다. */
internal fun restStatusOf(segments: List<LaneSegment>, state: ExerciseState): RestStatus? {
    if (state.phase != ExercisePhase.REST || state.startedAtMs <= 0L) return null
    val seg = segments.firstOrNull { it.isRest && state.beatIndex in it.startBeat until it.endBeat } ?: return null
    return RestStatus(state.beatIndex - seg.startBeat, seg.endBeat - seg.startBeat)
}

/** 채보 항목을 구간으로 묶어 현재 휴식 진행을 계산한다. */
internal fun restStatus(items: List<ChartItem>, state: ExerciseState): RestStatus? = restStatusOf(groupSegments(items), state)

/** 연속 동일 자세 또는 2~3동작 주기 반복(2세트 이상)을 하나의 롱노트 묶음으로 합친다. */
internal fun groupSegments(items: List<ChartItem>): List<LaneSegment> = buildList {
    var i = 0
    while (i < items.size) {
        val start = lastOrNull()?.endBeat ?: 0
        val cur = items[i]
        if (cur is ChartItem.Rest) {
            val run = items.drop(i).takeWhile { it is ChartItem.Rest }
            add(LaneSegment(start, start + run.sumOf { it.beats }, emptyList(), isRest = true))
            i += run.size
        } else if (cur is ChartItem.Pose) {
            val cyc = (2..3).firstNotNullOfOrNull { p ->
                val pat = items.drop(i).take(p).filterIsInstance<ChartItem.Pose>()
                if (pat.map(ChartItem.Pose::poseId).distinct().size < p) null
                else items.drop(i).withIndex()
                    .takeWhile { (k, v) -> v == pat[k % p] }
                    .takeIf { it.size >= p * 2 }
                    ?.map { it.value as ChartItem.Pose }
            }
            val grp = cyc ?: items.drop(i)
                .takeWhile { (it as? ChartItem.Pose)?.poseId == cur.poseId }
                .filterIsInstance<ChartItem.Pose>()
            val seq = grp.flatMap { p -> List(p.beats) { p.poseId } }
            add(LaneSegment(start, start + seq.size, seq))
            i += grp.size
        }
    }
}

internal fun nextPoseQueue(poses: List<String>, index: Int): List<String> =
    poses.drop(index + 1).filter { it != poses[index] }.distinct().take(2)

internal fun displayOffset(startBeat: Int, endBeat: Int, nowBeats: Float): Float? =
    if (nowBeats >= endBeat) null else (startBeat - nowBeats).coerceAtLeast(0f)

internal fun cardAlpha(endBeat: Int, nowBeats: Float, isLast: Boolean): Float =
    if (isLast) 1f else (endBeat - nowBeats).coerceIn(0f, 1f)

/** 목표 자세(#55)의 boneDirections를 우선 쓰고, 가짜 세션용(fake_*)만 기본값으로 둔다. */
internal fun defaultBones(poseId: String?): Map<Bone, Float> =
    TARGET_POSES.firstOrNull { it.id == poseId }?.boneDirections ?: when (poseId) {
        "fake_a" -> standingBones(la = -90f, lf = -90f)
        "fake_b" -> standingBones(la = -120f, lf = -120f, ra = -60f, rf = -60f, lt = 115f, ls = 115f, rt = 65f, rs = 65f)
        "fake_c" -> standingBones(la = 180f, lf = 180f, ra = 0f, rf = 0f)
        else -> standingBones()
    }

private fun standingBones(
    torso: Float = -90f, la: Float = 100f, lf: Float = 90f, ra: Float = 80f, rf: Float = 90f,
    lt: Float = 95f, ls: Float = 90f, rt: Float = 85f, rs: Float = 90f,
) = mapOf(
    Bone.TORSO to torso, Bone.NECK to torso,
    Bone.LEFT_UPPER_ARM to la, Bone.LEFT_FOREARM to lf,
    Bone.RIGHT_UPPER_ARM to ra, Bone.RIGHT_FOREARM to rf,
    Bone.LEFT_THIGH to lt, Bone.LEFT_SHIN to ls,
    Bone.RIGHT_THIGH to rt, Bone.RIGHT_SHIN to rs,
)

/** 운동 박자를 따라 채보를 그리며 휴식 중에는 멈춤 카드를 표시한다. */
@Composable
fun ChartLane(
    chart: Chart,
    state: ExerciseState,
    modifier: Modifier = Modifier,
    poseBones: (String) -> Map<Bone, Float>? = { null },
) {
    val segments = remember(chart.items) { groupSegments(chart.items) }
    val elapsedMs = rememberElapsedMs(state)
    val colors = MaterialTheme.colorScheme
    val isRest = state.phase == ExercisePhase.REST
    val laneBg by animateColorAsState(if (isRest) colors.surfaceVariant else colors.surface, tween(220), label = "laneBg")
    val accent by animateColorAsState(if (isRest) colors.onSurfaceVariant else colors.primary, tween(220), label = "laneAccent")
    val cardSurface = if (isRest) colors.surface else colors.surfaceVariant
    val poseFg = if (isRest) colors.onSurfaceVariant else colors.onSurface
    val textMeasurer = rememberTextMeasurer()
    val stopLabelCache = remember { arrayOfNulls<Pair<Float, TextLayoutResult>>(1) }
    Canvas(modifier.background(laneBg).clipToBounds()) {
        val beatMs = (60_000L / chart.bpm.coerceAtLeast(1)).coerceAtLeast(1L)
        val nowBeats = elapsedMs.value.toFloat() / beatMs
        val beatW = 96.dp.toPx()
        val side = minOf(82.dp.toPx(), size.height * 0.54f / CARD_ASPECT)
        val cardH = side * CARD_ASPECT
        val judgeX = 24.dp.toPx()
        val top = (size.height - cardH) * 0.68f
        val corner = CornerRadius(12.dp.toPx())

        for (k in nowBeats.toInt()..nowBeats.toInt() + (size.width / beatW).toInt() + 1) {
            val x = judgeX + (k - nowBeats) * beatW
            drawLine(colors.outline, Offset(x, top - 8.dp.toPx()), Offset(x, top + cardH + 8.dp.toPx()), 1.dp.toPx())
        }
        segments.forEachIndexed { idx, seg ->
            val offset = displayOffset(seg.startBeat, seg.endBeat, nowBeats) ?: return@forEachIndexed
            val headX = judgeX + offset * beatW
            if (headX > size.width) return@forEachIndexed
            val fade = cardAlpha(seg.endBeat, nowBeats, idx == segments.lastIndex)
            val active = nowBeats >= seg.startBeat
            val tailRight = judgeX + (seg.endBeat - 1 - nowBeats) * beatW + side
            if (!seg.isRest && tailRight > headX + side * 0.55f) {
                drawLongBar(seg, nowBeats, judgeX, headX, tailRight, top, side, cardH, beatW, fade, accent)
            }
            if (seg.isRest) {
                val fgAlpha = (if (active) 0.95f else 0.72f) * fade
                // 카드 크기에 비례한 px 크기로 재고 너비를 카드 안으로 제한해 시스템 글꼴 배율과 상관없이 넘치지 않게 한다.
                val stopLabel = stopLabelCache[0]?.takeIf { it.first == side }?.second ?: textMeasurer.measure(
                    text = "STOP / REST",
                    style = TextStyle(fontSize = (side * 0.1f).toSp(), fontWeight = FontWeight.Bold),
                    overflow = TextOverflow.Clip,
                    softWrap = false,
                    maxLines = 1,
                    constraints = Constraints(maxWidth = (side * 0.9f).toInt()),
                ).also { stopLabelCache[0] = side to it }
                drawStopCard(
                    topLeft = Offset(headX, top),
                    side = side,
                    radius = 12.dp.toPx(),
                    fill = cardSurface.copy(alpha = fade),
                    border = colors.outline.copy(alpha = fade),
                    fg = colors.onSurfaceVariant.copy(alpha = fgAlpha),
                    label = stopLabel,
                )
                return@forEachIndexed
            }
            val localF = if (active) nowBeats - seg.startBeat else 0f
            val local = localF.toInt().coerceIn(0, seg.poses.lastIndex)
            val curId = seg.poses[local]
            val queue = nextPoseQueue(seg.poses, local)
            val switching = active && local + 1 < seg.poses.size && seg.poses[local + 1] != curId
            val rawT = if (switching) ((localF - floor(localF) - 0.72f) / 0.28f).coerceIn(0f, 1f) else 0f
            val ease = rawT * rawT * (3f - 2f * rawT)
            val s1 = side * 0.58f
            val s1Pos = Offset(headX + side * 0.58f, top - s1 * 0.86f)
            val s2 = side * 0.46f
            val s2Pos = Offset(s1Pos.x + s1 * 0.72f, s1Pos.y - s2 * 0.22f)
            if (queue.size >= 2) {
                val a = lerp(0.65f, 0.92f, ease) * fade
                drawPoseCard(
                    bones = poseBones(queue[1]) ?: defaultBones(queue[1]),
                    topLeft = Offset(lerp(s2Pos.x, s1Pos.x, ease), lerp(s2Pos.y, s1Pos.y, ease)),
                    side = lerp(s2, s1, ease),
                    radius = 8.dp.toPx(),
                    fill = cardSurface.copy(alpha = a),
                    border = colors.outline.copy(alpha = a),
                    fg = colors.onSurfaceVariant.copy(alpha = a),
                )
            }
            val mainAlpha = (1f - 0.75f * ease) * fade
            drawPoseCard(
                bones = poseBones(curId) ?: defaultBones(curId),
                topLeft = Offset(headX, top),
                side = side,
                radius = 12.dp.toPx(),
                fill = cardSurface.copy(alpha = mainAlpha),
                border = colors.outline.copy(alpha = mainAlpha),
                fg = poseFg.copy(alpha = mainAlpha),
            )
            if (queue.isNotEmpty()) {
                val a = lerp(0.92f, 1f, ease) * fade
                drawPoseCard(
                    bones = poseBones(queue[0]) ?: defaultBones(queue[0]),
                    topLeft = Offset(lerp(s1Pos.x, headX, ease), lerp(s1Pos.y, top, ease)),
                    side = lerp(s1, side, ease),
                    radius = lerp(8.dp.toPx(), 12.dp.toPx(), ease),
                    fill = cardSurface.copy(alpha = a),
                    border = accent.copy(alpha = lerp(0.55f, 0.9f, ease) * fade),
                    fg = poseFg.copy(alpha = a),
                    strokeWidth = 1.3.dp.toPx(),
                )
            }
        }
        val inWorkout = state.startedAtMs > 0L && state.phase == ExercisePhase.PLAYING
        val pulse = if (inWorkout) (1f - (nowBeats - floor(nowBeats)) / 0.34f).coerceIn(0f, 1f) else 0f
        if (pulse > 0f) {
            val exp = pulse * 3.2.dp.toPx()
            drawRoundRect(colors.primary.copy(alpha = 0.13f * pulse), Offset(judgeX, top), Size(side, cardH), corner)
            // 판정 타이밍에 판정 칸 카드가 짧게 번쩍인다(흰빛 최대 22%, 0.3박 동안 사라짐)
            val flash = (1f - (nowBeats - floor(nowBeats)) / FLASH_BEATS).coerceIn(0f, 1f)
            if (flash > 0f) drawRoundRect(Color.White.copy(alpha = 0.22f * flash), Offset(judgeX, top), Size(side, cardH), corner)
            drawRoundRect(
                color = colors.primary.copy(alpha = 0.42f * pulse),
                topLeft = Offset(judgeX - exp, top - exp),
                size = Size(side + exp * 2, cardH + exp * 2),
                cornerRadius = CornerRadius(12.dp.toPx() + exp),
                style = Stroke((2 + pulse * 2.8f).dp.toPx()),
            )
        }
        drawRoundRect(accent, Offset(judgeX, top), Size(side, cardH), corner, Stroke((2 + pulse).dp.toPx()))
    }
}

private fun DrawScope.drawLongBar(
    seg: LaneSegment,
    nowBeats: Float,
    judgeX: Float,
    headX: Float,
    tailRight: Float,
    top: Float,
    side: Float,
    cardH: Float,
    beatW: Float,
    fade: Float,
    primary: Color,
) {
    val barH = side * 0.52f
    val barTop = top + (cardH - barH) / 2
    val barLeft = headX + side * 0.5f
    val barSize = Size(tailRight - barLeft, barH)
    val barCorner = CornerRadius(8.dp.toPx())
    drawRoundRect(primary.copy(alpha = 0.12f * fade), Offset(barLeft, barTop), barSize, barCorner)
    drawRoundRect(primary.copy(alpha = 0.45f * fade), Offset(barLeft, barTop), barSize, barCorner, Stroke(1.2.dp.toPx()))
    for (k in seg.startBeat + 1 until seg.endBeat) {
        val tx = judgeX + (k - nowBeats) * beatW + side * 0.5f
        if (tx !in (headX + side + 3.dp.toPx())..(tailRight - 5.dp.toPx())) continue
        val cy = barTop + barH / 2
        val r = 3.2.dp.toPx()
        if (seg.poses[k - seg.startBeat] != seg.poses[k - seg.startBeat - 1]) {
            rotate(45f, Offset(tx, cy)) {
                drawRect(primary.copy(alpha = 0.85f * fade), Offset(tx - r, cy - r), Size(r * 2, r * 2))
            }
        } else {
            drawCircle(primary.copy(alpha = 0.55f * fade), 2.5.dp.toPx(), Offset(tx, cy))
        }
    }
}

private fun DrawScope.drawPoseCard(
    bones: Map<Bone, Float>,
    topLeft: Offset,
    side: Float,
    radius: Float,
    fill: Color,
    border: Color,
    fg: Color,
    strokeWidth: Float = 1.dp.toPx(),
) {
    val sz = Size(side, side * CARD_ASPECT)
    drawRoundRect(fill, topLeft, sz, CornerRadius(radius))
    drawRoundRect(border, topLeft, sz, CornerRadius(radius), Stroke(strokeWidth))
    drawPoseStick(bones, topLeft, sz, fg, centered = true)
}

/** 신호등 보행자 멈춤 실루엣과 `STOP / REST` 라벨이 담긴 휴식 카드를 그린다 (#33). */
private fun DrawScope.drawStopCard(
    topLeft: Offset, side: Float, radius: Float,
    fill: Color, border: Color, fg: Color, label: TextLayoutResult,
) {
    val sz = Size(side, side * CARD_ASPECT)
    drawRoundRect(fill, topLeft, sz, CornerRadius(radius))
    drawRoundRect(border, topLeft, sz, CornerRadius(radius), Stroke(1.dp.toPx()))
    val cx = topLeft.x + side / 2f
    val ty = topLeft.y + side * (CARD_ASPECT - 1f) / 2f // 정사각 그림을 세로 카드 가운데에
    drawCircle(fg, side * 0.072f, Offset(cx, ty + side * 0.19f))
    drawRoundRect(
        color = fg,
        topLeft = Offset(cx - side * 0.105f, ty + side * 0.285f),
        size = Size(side * 0.21f, side * 0.22f),
        cornerRadius = CornerRadius(side * 0.055f),
    )
    val armW = side * 0.048f
    drawLine(fg, Offset(cx - side * 0.145f, ty + side * 0.31f), Offset(cx - side * 0.145f, ty + side * 0.49f), armW, StrokeCap.Round)
    drawLine(fg, Offset(cx + side * 0.145f, ty + side * 0.31f), Offset(cx + side * 0.145f, ty + side * 0.49f), armW, StrokeCap.Round)
    val legW = side * 0.056f
    drawLine(fg, Offset(cx - side * 0.052f, ty + side * 0.49f), Offset(cx - side * 0.052f, ty + side * 0.70f), legW, StrokeCap.Round)
    drawLine(fg, Offset(cx + side * 0.052f, ty + side * 0.49f), Offset(cx + side * 0.052f, ty + side * 0.70f), legW, StrokeCap.Round)
    val lx = cx - label.size.width / 2f
    drawText(label, color = fg, topLeft = Offset(lx, ty + side * 0.76f))
}

@Composable
private fun rememberElapsedMs(state: ExerciseState): State<Long> {
    val now = remember(state.startedAtMs) { mutableLongStateOf(state.beatTimeMs) }
    LaunchedEffect(state.startedAtMs, state.phase) {
        if (state.startedAtMs > 0L && state.phase != ExercisePhase.FINISHED) {
            while (true) {
                withFrameMillis { now.longValue = SystemClock.elapsedRealtime() - state.startedAtMs }
            }
        }
    }
    return remember(now, state) {
        derivedStateOf { maxOf(if (state.startedAtMs <= 0L) 0L else now.longValue, state.beatTimeMs) }
    }
}

/** 채보 카드 세로:가로 비율. 정사각보다 조금 길게 해 서 있는 자세가 작아 보이지 않게 한다. */
private const val CARD_ASPECT = 1.2f

/** 판정 칸이 번쩍인 뒤 사라지는 길이(박). */
private const val FLASH_BEATS = 0.3f

/**
 * 거울 화면 기준(사용자 실제 왼쪽 = 화면 왼쪽 -x) 표준 비율 막대 사람을 그린다. [thickness]는 선 굵기(키의 1/11 단위)다.
 * [centered]면 팔다리 끝까지 포함한 그림 전체를 [size] 가운데에 두고, 넘치면 줄인다(채보 카드용).
 * 아니면 엉덩이를 가로 가운데 고정점에 둔다(자세 비교 패널은 사용자 뼈대와 같은 기준점을 써야 한다).
 */
internal fun DrawScope.drawPoseStick(
    bones: Map<Bone, Float>,
    topLeft: Offset,
    size: Size,
    color: Color,
    thickness: Float = 0.55f,
    centered: Boolean = false,
) {
    val u0 = minOf(size.height, size.width * 11f / 9f) / 11f
    val lines = mutableListOf<Pair<Offset, Offset>>()
    fun step(from: Offset, bone: Bone, len: Float, draw: Boolean = true): Offset {
        val fallback = if (bone == Bone.TORSO || bone == Bone.NECK) -90f else 90f
        val rad = Math.toRadians((bones[bone] ?: fallback).toDouble())
        val end = from + Offset(cos(rad).toFloat(), sin(rad).toFloat()) * len
        if (draw) lines += from to end
        return end
    }
    // 키 1 = 11단위인 단위 좌표에서 먼저 그림을 만든다(엉덩이 = 원점)
    val hip = Offset.Zero
    val neck = step(hip, Bone.TORSO, 2.5f)
    val head = step(neck, Bone.NECK, 1.1f, draw = false)
    step(step(neck + Offset(-0.75f, 0.2f), Bone.LEFT_UPPER_ARM, 1.4f), Bone.LEFT_FOREARM, 1.3f)
    step(step(neck + Offset(0.75f, 0.2f), Bone.RIGHT_UPPER_ARM, 1.4f), Bone.RIGHT_FOREARM, 1.3f)
    step(step(hip + Offset(-0.55f, 0f), Bone.LEFT_THIGH, 1.8f), Bone.LEFT_SHIN, 1.8f)
    step(step(hip + Offset(0.55f, 0f), Bone.RIGHT_THIGH, 1.8f), Bone.RIGHT_SHIN, 1.8f)
    val headR = 0.85f
    val (u, origin) = if (centered) {
        val pad = thickness / 2
        val xs = lines.flatMap { listOf(it.first.x, it.second.x) } + listOf(head.x - headR, head.x + headR)
        val ys = lines.flatMap { listOf(it.first.y, it.second.y) } + listOf(head.y - headR, head.y + headR)
        val w = xs.max() - xs.min() + 2 * pad
        val h = ys.max() - ys.min() + 2 * pad
        // 카드 안쪽 여백 12%를 남기고, 원래 크기보다 키우지는 않는다
        val u = minOf(u0, size.width * 0.76f / w, size.height * 0.76f / h)
        val cx = (xs.max() + xs.min()) / 2
        val cy = (ys.max() + ys.min()) / 2
        u to Offset(topLeft.x + size.width / 2 - cx * u, topLeft.y + size.height / 2 - cy * u)
    } else {
        u0 to Offset(topLeft.x + size.width / 2, topLeft.y + 5.8f * u0)
    }
    val w = thickness * u
    lines.forEach { (a, b) -> drawLine(color, origin + a * u, origin + b * u, w, StrokeCap.Round) }
    drawCircle(color, headR * u, origin + head * u)
}
