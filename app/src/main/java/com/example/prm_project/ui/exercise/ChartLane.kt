package com.example.prm_project.ui.exercise

import android.os.SystemClock
import androidx.compose.foundation.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.unit.dp
import com.example.prm_project.model.*
import kotlin.math.*

internal data class LaneSegment(val startBeat: Int, val endBeat: Int, val poses: List<String>, val isRest: Boolean = poses.isEmpty())

/** 연속된 같은 자세나 [A, B, A, B...] 교대 반복(2세트 이상)을 하나의 롱노트 묶음으로 합친다. */
internal fun groupSegments(items: List<ChartItem>): List<LaneSegment> = buildList {
    var i = 0; var beat = 0
    while (i < items.size) when (val cur = items[i]) {
        is ChartItem.Rest -> {
            val run = items.subList(i, items.size).takeWhile { it is ChartItem.Rest }
            val b = run.sumOf { it.beats }; add(LaneSegment(beat, beat + b, emptyList(), true)); beat += b; i += run.size
        }
        is ChartItem.Pose -> {
            val next = items.getOrNull(i + 1) as? ChartItem.Pose
            val rep = items.subList(i, items.size).withIndex().takeWhile { (k, it) -> next != null && cur.poseId != next.poseId && it == if (k % 2 == 0) cur else next }
            val grp = rep.takeIf { it.size >= 4 }?.map { it.value as ChartItem.Pose } ?: items.subList(i, items.size).takeWhile { (it as? ChartItem.Pose)?.poseId == cur.poseId }.map { it as ChartItem.Pose }
            val seq = grp.flatMap { p -> List(p.beats) { p.poseId } }; add(LaneSegment(beat, beat + seq.size, seq)); beat += seq.size; i += grp.size
        }
    }
}

internal fun displayOffset(startBeat: Int, endBeat: Int, nowBeats: Float): Float? = if (nowBeats >= endBeat) null else (startBeat - nowBeats).coerceAtLeast(0f)
internal fun cardAlpha(endBeat: Int, nowBeats: Float, isLast: Boolean): Float = if (isLast) 1f else (endBeat - nowBeats).coerceIn(0f, 1f)
internal fun defaultBones(poseId: String?): Map<Bone, Float> = when (poseId) {
    "fake_a", "left_arm_up" -> standingBones(la = -90f, lf = -90f)
    "fake_b", "jumping_jack" -> standingBones(la = -60f, lf = -60f, ra = -120f, rf = -120f, lt = 65f, ls = 65f, rt = 115f, rs = 115f)
    "fake_c", "t_pose" -> standingBones(la = 0f, lf = 0f, ra = 180f, rf = 180f)
    "squat" -> standingBones(torso = -125f, la = 180f, lf = 180f, ra = 180f, rf = 180f, lt = 160f, ls = 60f, rt = 160f, rs = 60f)
    "lunge" -> standingBones(la = 60f, lf = 165f, ra = 60f, rf = 165f, lt = 80f, ls = -10f, rt = 180f, rs = 90f)
    "high_knee" -> standingBones(la = 60f, lf = 150f, ra = 135f, rf = -135f, lt = 180f, ls = 90f, rt = 90f)
    else -> standingBones()
}
private fun standingBones(torso: Float = -90f, la: Float = 80f, lf: Float = 90f, ra: Float = 100f, rf: Float = 90f, lt: Float = 85f, ls: Float = 90f, rt: Float = 95f, rs: Float = 90f) = mapOf(
    Bone.TORSO to torso, Bone.NECK to torso, Bone.LEFT_UPPER_ARM to la, Bone.LEFT_FOREARM to lf, Bone.RIGHT_UPPER_ARM to ra,
    Bone.RIGHT_FOREARM to rf, Bone.LEFT_THIGH to lt, Bone.LEFT_SHIN to ls, Bone.RIGHT_THIGH to rt, Bone.RIGHT_SHIN to rs,
)

/** 다가오는 채보 레인. 운동 유지·반복은 판정 칸 뒤로 긴 직사각형 롱바를 잇고 휴식은 은은한 단일 카드로 둔다. */
@Composable
fun ChartLane(chart: Chart, state: ExerciseState, modifier: Modifier = Modifier, poseBones: (String) -> Map<Bone, Float>? = { null }) {
    val segments = remember(chart.items) { groupSegments(chart.items) }
    val elapsedMs = rememberElapsedMs(state); val colors = MaterialTheme.colorScheme
    Canvas(modifier.background(colors.surface).clipToBounds()) {
        val nowBeats = elapsedMs.value.toFloat() / (60_000L / chart.bpm.coerceAtLeast(1)).coerceAtLeast(1L)
        val beatW = 96.dp.toPx(); val side = minOf(88.dp.toPx(), size.height * 0.8f); val card = Size(side, side)
        val judgeX = 24.dp.toPx(); val top = (size.height - side) / 2; val corner = CornerRadius(12.dp.toPx())
        for (k in nowBeats.toInt()..nowBeats.toInt() + (size.width / beatW).toInt() + 1) {
            drawLine(colors.outline, Offset(judgeX + (k - nowBeats) * beatW, top - 10.dp.toPx()), Offset(judgeX + (k - nowBeats) * beatW, top + side + 10.dp.toPx()), 1.dp.toPx())
        }
        segments.forEachIndexed { idx, seg ->
            val headX = judgeX + (displayOffset(seg.startBeat, seg.endBeat, nowBeats) ?: return@forEachIndexed) * beatW
            if (headX > size.width) return@forEachIndexed
            val fade = cardAlpha(seg.endBeat, nowBeats, idx == segments.lastIndex); val active = nowBeats >= seg.startBeat
            val tailRight = judgeX + (seg.endBeat - 1 - nowBeats) * beatW + side
            if (!seg.isRest && tailRight > headX + side * 0.55f) {
                val barH = side * 0.54f; val barTop = top + (side - barH) / 2; val barLeft = headX + side * 0.5f
                val barSize = Size(tailRight - barLeft, barH); val barCorner = CornerRadius(8.dp.toPx())
                drawRoundRect(colors.primary.copy(alpha = 0.12f * fade), Offset(barLeft, barTop), barSize, barCorner)
                drawRoundRect(colors.primary.copy(alpha = 0.45f * fade), Offset(barLeft, barTop), barSize, barCorner, Stroke(1.2.dp.toPx()))
                for (k in seg.startBeat + 1 until seg.endBeat) {
                    val tx = judgeX + (k - nowBeats) * beatW + side * 0.5f; val cy = barTop + barH / 2; val r = 3.2.dp.toPx()
                    if (tx !in (headX + side + 3.dp.toPx())..(tailRight - 5.dp.toPx())) continue
                    if (seg.poses[k - seg.startBeat] != seg.poses[k - seg.startBeat - 1]) {
                        rotate(45f, Offset(tx, cy)) { drawRect(colors.primary.copy(alpha = 0.85f * fade), Offset(tx - r, cy - r), Size(r * 2, r * 2)) }
                    } else drawCircle(colors.primary.copy(alpha = 0.55f * fade), 2.5.dp.toPx(), Offset(tx, cy))
                }
            }
            val boxAlpha = (if (seg.isRest && active) 0.65f else 1f) * fade
            drawRoundRect((if (seg.isRest) colors.outline else colors.surfaceVariant).copy(alpha = boxAlpha), Offset(headX, top), card, corner)
            drawRoundRect(colors.outline.copy(alpha = boxAlpha), Offset(headX, top), card, corner, Stroke(1.dp.toPx()))
            if (seg.isRest) drawPoseStick(standingBones(), Offset(headX, top), card, colors.onSurfaceVariant.copy(alpha = 0.52f * fade)) else {
                val local = if (active) (nowBeats.toInt() - seg.startBeat).coerceIn(0, seg.poses.lastIndex) else 0
                val curId = seg.poses[local]; val nextId = seg.poses.getOrNull(local + 1)
                if (active && nextId != null && nextId != curId) drawPoseStick(poseBones(nextId) ?: defaultBones(nextId), Offset(headX, top), card, colors.onSurfaceVariant.copy(alpha = 0.2f * fade))
                drawPoseStick(poseBones(curId) ?: defaultBones(curId), Offset(headX, top), card, colors.onSurface.copy(alpha = fade))
            }
        }
        val pulse = if (state.startedAtMs > 0L && state.phase == ExercisePhase.PLAYING) (1f - (nowBeats - floor(nowBeats)) / 0.34f).coerceIn(0f, 1f) else 0f
        if (pulse > 0f) {
            val exp = pulse * 3.2.dp.toPx(); drawRoundRect(colors.primary.copy(alpha = 0.13f * pulse), Offset(judgeX, top), card, corner)
            drawRoundRect(colors.primary.copy(alpha = 0.42f * pulse), Offset(judgeX - exp, top - exp), Size(side + exp * 2, side + exp * 2), CornerRadius(12.dp.toPx() + exp), Stroke((2 + pulse * 2.8f).dp.toPx()))
        }
        drawRoundRect(if (state.phase == ExercisePhase.REST) colors.onSurfaceVariant else colors.primary, Offset(judgeX, top), card, corner, Stroke((2 + pulse).dp.toPx()))
    }
}

@Composable
private fun rememberElapsedMs(state: ExerciseState): State<Long> {
    val now = remember(state.startedAtMs) { mutableLongStateOf(state.beatTimeMs) }
    LaunchedEffect(state.startedAtMs, state.phase) {
        if (state.startedAtMs > 0L && state.phase != ExercisePhase.FINISHED) while (true) withFrameMillis { now.longValue = SystemClock.elapsedRealtime() - state.startedAtMs }
    }
    return remember(now, state) { derivedStateOf { maxOf(if (state.startedAtMs <= 0L) 0L else now.longValue, state.beatTimeMs) } }
}

private fun DrawScope.drawPoseStick(bones: Map<Bone, Float>, topLeft: Offset, size: Size, color: Color) {
    val u = size.height / 11f; val w = 0.55f * u
    fun step(from: Offset, bone: Bone, len: Float, draw: Boolean = true): Offset {
        val rad = Math.toRadians((bones[bone] ?: if (bone == Bone.TORSO || bone == Bone.NECK) -90f else 90f).toDouble())
        return (from + Offset(cos(rad).toFloat(), sin(rad).toFloat()) * (len * u)).also { if (draw) drawLine(color, from, it, w, StrokeCap.Round) }
    }
    val hip = Offset(topLeft.x + size.width / 2, topLeft.y + 5.8f * u); val neck = step(hip, Bone.TORSO, 2.5f)
    drawCircle(color, 0.85f * u, step(neck, Bone.NECK, 1.1f, draw = false))
    step(step(neck + Offset(0.75f * u, 0.2f * u), Bone.LEFT_UPPER_ARM, 1.4f), Bone.LEFT_FOREARM, 1.3f)
    step(step(neck + Offset(-0.75f * u, 0.2f * u), Bone.RIGHT_UPPER_ARM, 1.4f), Bone.RIGHT_FOREARM, 1.3f)
    step(step(hip + Offset(0.55f * u, 0f), Bone.LEFT_THIGH, 1.8f), Bone.LEFT_SHIN, 1.8f)
    step(step(hip + Offset(-0.55f * u, 0f), Bone.RIGHT_THIGH, 1.8f), Bone.RIGHT_SHIN, 1.8f)
}
