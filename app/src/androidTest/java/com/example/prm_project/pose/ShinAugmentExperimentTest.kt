package com.example.prm_project.pose

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.media.MediaMetadataRetriever
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 측정용 실험: 정강이가 조금만 보일 때 MediaPipe가 발목을 찾도록 입력 이미지를 보강하는 방법 비교. 판정 기준이 아니다.
 *
 * 1. 정답: 녹화 원본(자르지 않음)을 앱과 같은 방식으로 넣어, 엉덩이·무릎·발목을 모두 확실히 잡은 다리를 정답으로 둔다.
 * 2. 자르기: 무릎과 발목 사이 [CUT_RATIOS] 지점에서 모든 프레임을 잘라 정강이가 일부만 보이게 만든다(크기 고정).
 * 3. 방법별로 잘린 이미지를 보강해 MediaPipe에 넣고 정답과 비교한다. 각 방법은 앱처럼 직전 프레임 자기 결과만 쓴다.
 *    - 배경만: 맨 아랫줄만 늘림
 *    - 현재(단면): 앱의 [LimbExtender]
 *    - C 옆윤곽: 무릎 아래 다리 왼쪽·오른쪽 윤곽선 기울기의 평균으로 방향을 잡은 일정 두께 띠
 *    - A MP발목: 직전 프레임 MediaPipe 발목(신뢰도 무관) 쪽으로 그은 띠
 *    - B 시간: 0.5초 전까지 보였던 무릎 각도(허벅지 대비 정강이 각도)와 정강이 비율로 그은 띠
 *    - D 템플릿: 0.5초 전까지 보였던 정강이·발 이미지를 무릎에 붙여 보이는 부분과 색 오차가 가장 작은 각도로 붙임
 *    - E: 3D 모델. 뼈 길이·각도는 MediaPipe 3D 좌표, 무릎은 경첩, 발목은 바닥 높이에 고정. 경첩 평면에서 굽힘 θ(0~150°)를
 *      바닥 높이에 닿게 골라 그 발목 쪽으로 띠를 긋는다. E 훑기 = 0.5초 전까지 정답의 3D 정강이 길이·발목 y 중앙값,
 *      E 서기+기본값 = 정강이 = 3D 허벅지 길이, 바닥 = 똑바로 선 프레임의 무릎 y + 허벅지 길이(발목 정보 안 씀)
 *    B·D는 "0.5초 전까지는 다리 전체가 보였다"고 가정한다(정답 패스의 [MEMORY_GAP] 프레임 전 기록).
 *
 * 출력(앱 내부 `files/replay/shin/`): `shin.csv`(프레임별), `summary.txt`, 자른 단계별 영상 `shin_<비율>/`
 * (한 화면에 방법 6개: 노란 선 = 자른 곳, 초록 원 = 정답 무릎·발목, 자홍 = MediaPipe 무릎→발목, 하늘 점 = 방법이 그린 발목 끝).
 */
@RunWith(AndroidJUnit4::class)
class ShinAugmentExperimentTest {

    private enum class Leg(val hip: Int, val knee: Int, val ankle: Int, val short: String) {
        LEFT(23, 25, 27, "L"), RIGHT(24, 26, 28, "R"),
    }

    private enum class Method(val label: String) {
        NONE("배경만"), CURRENT("현재(단면)"), CONTOUR("C 옆윤곽"), PREV_ANKLE("A MP발목"), TEMPORAL("B 시간"), TEMPLATE("D 템플릿"),
        E1("E 훑기"), E2("E 서기+기본값"), E3("E 서기+카메라높이"), E3B("E3 정강이0.85"),
        E4A("C방향+E3바닥"), E4B("C방향+E3바닥 0.85");

        /** 바닥을 카메라 높이로 정하는 방법(E3 계열) */
        val cameraFloor get() = this == E3 || this == E3B || this == E4A || this == E4B

        /** 정강이 = 3D 허벅지 길이 × 이 비율. 0.85는 이 녹화 하나로 맞춘 값이라 과적합 위험이 있다 */
        val shinRatio get() = if (this == E3B || this == E4B) 0.85f else 1.0f
    }

    private data class P(val x: Float, val y: Float)

    /** MediaPipe 3D 좌표(미터, 엉덩이 중심, y 아래). */
    private data class V3(val x: Float, val y: Float, val z: Float) {
        operator fun minus(o: V3) = V3(x - o.x, y - o.y, z - o.z)
        operator fun plus(o: V3) = V3(x + o.x, y + o.y, z + o.z)
        operator fun times(s: Float) = V3(x * s, y * s, z * s)
        operator fun unaryMinus() = V3(-x, -y, -z)
        infix fun dot(o: V3) = x * o.x + y * o.y + z * o.z
        infix fun cross(o: V3) = V3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
        val length get() = kotlin.math.sqrt(this dot this)
        fun unit(): V3? = length.takeIf { it > 1e-6f }?.let { this * (1f / it) }
    }

    /** 이미지 = (cx, cy) + ppm × (월드 x, 월드 y). */
    private class Scale(val ppm: Float, val cx: Float, val cy: Float)

    private class LegTruth(val hip: P, val knee: P, val ankle: P) {
        val thigh = dist(hip, knee)
    }

    private class Template(val thigh: Float, val shin: Float, val colors: IntArray, val person: BooleanArray)
    private class Memory(val rel: Float, val ratio: Float)
    private class TruthFrame(
        val legs: Map<Leg, LegTruth>, val templates: Map<Leg, Template>, val memory: Map<Leg, Memory>,
        val shinW: Map<Leg, Float>, // 3D 정강이 길이(미터)
        val ppm: Float?, // 이 프레임 이미지↔3D 축척(앞뒤 이동 확인용)
    )

    /** 잘린 화면 안 다리 윤곽: 행마다 왼쪽·오른쪽 끝(포함). */
    private class Contour(val ys: List<Int>, val ls: List<Int>, val rs: List<Int>)

    private class Stats {
        var n = 0
        var drawn = 0
        val mpErr = ArrayList<Float>()
        val lik = ArrayList<Float>()
        val kneeErr = ArrayList<Float>()
        val drawnErr = ArrayList<Float>()
        val reasons = HashMap<String, Int>() // 못 그린 이유(모든 프레임)
        var rootFound = 0 // E: 바닥 높이 식의 근을 찾은 횟수
        var rootFallback = 0 // E: 근이 없어 오차 최소 각도를 쓴 횟수
        val thetas = ArrayList<Float>() // E: 고른 무릎 굽힘 각도(도)
        val cameraHeights = ArrayList<Float>() // E3: 똑바로 선 프레임마다 잰 카메라 높이(미터, 발목 평면 기준)
    }

    private lateinit var truths: List<TruthFrame?>
    private lateinit var lastSeen: Map<Leg, IntArray> // 프레임 f 이하에서 정답이 있던 마지막 프레임(없으면 -1)
    private val csv = StringBuilder("frame,cut,leg,method,valid,mpAnkleErr,mpAnkleLik,kneeErr,drawnErr\n")

    // 돌릴 방법: -e methods NONE,CURRENT,CONTOUR,E2,E3 (없으면 전부)
    private val methods: List<Method> =
        InstrumentationRegistry.getArguments().getString("methods")?.split(",")?.map { Method.valueOf(it.trim()) } ?: Method.entries

    /** 자르기 전 실제 화면(어두운 띠 제외)의 세로 중심. 카메라 주점 y로 본다(E3). */
    private var principalY = 0f

    // 방법별 동시 처리(기본 켬). -e parallel false 면 차례로
    private val parallel = InstrumentationRegistry.getArguments().getString("parallel") != "false"

    @Test
    fun compareShinAugmentation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val input = File(context.getExternalFilesDir(null), "pose_camera").listFiles()?.maxByOrNull { it.lastModified() }
        assumeTrue("no camera recording", input != null)
        val out = File(context.filesDir, "replay/shin").apply { mkdirs() }

        val retriever = MediaMetadataRetriever().apply { setDataSource(input!!.path) }
        // 빠른 확인용: -e maxFrames N
        val limit = InstrumentationRegistry.getArguments().getString("maxFrames")?.toIntOrNull() ?: Int.MAX_VALUE
        val count = minOf(limit, retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)!!.toInt())
        val summary = StringBuilder()
        try {
            truthPass(context, retriever, count)
            summary.append("방법: ${methods.joinToString { it.label }}, 화면 세로 중심(카메라 주점 y) %.0f\n".format(principalY))
            val legs = truths.filterNotNull().flatMap { it.legs.values }
            val kneeY = median(legs.map { it.knee.y })
            val ankleY = median(legs.map { it.ankle.y })
            summary.append("정답 다리 ${legs.size}개 (프레임 $count), 무릎 y 중앙값 %.0f, 발목 y 중앙값 %.0f\n".format(kneeY, ankleY))
            summary.append("오차 = 정답과 거리 / 정답 허벅지 길이 (낮을수록 좋음)\n")
            for (r in CUT_RATIOS) {
                val cut = (kneeY + r * (ankleY - kneeY)).roundToInt()
                val stats = runCut(context, retriever, count, cut, r, out)
                summary.append("\n[자른 곳 r=$r, y=$cut: 정강이 약 ${(r * 100).toInt()}% 보임]\n")
                summary.append("방법          n   그림%  MP발목오차(중앙/90%)  발목신뢰도(평균/≥0.5)  무릎오차(중앙)  그린끝오차(중앙)\n")
                for (m in methods) {
                    val s = stats.getValue(m)
                    summary.append(
                        "%-10s %4d  %4.0f%%   %.2f / %.2f          %.2f / %3.0f%%            %.2f           %s\n".format(
                            m.label, s.n, pct(s.drawn, s.n), median(s.mpErr), p90(s.mpErr), s.lik.average().toFloat(),
                            pct(s.lik.count { it >= 0.5f }, s.lik.size), median(s.kneeErr),
                            if (s.drawnErr.isEmpty()) "-" else "%.2f".format(median(s.drawnErr)),
                        ),
                    )
                    if (s.reasons.isNotEmpty()) summary.append("    못 그린 이유: ${s.reasons.entries.sortedByDescending { it.value }.joinToString { "${it.key} ${it.value}" }}\n")
                    if (s.rootFound + s.rootFallback > 0) {
                        summary.append("    θ 근 찾음 ${s.rootFound} / 대체(오차 최소) ${s.rootFallback}, θ 중앙값 %.0f°\n".format(median(s.thetas)))
                        if (s.cameraHeights.isNotEmpty()) {
                            summary.append("    카메라 높이 Hc 10%%·중앙·90%%: %.2f / %.2f / %.2f m (${s.cameraHeights.size}번 잼)\n".format(p10(s.cameraHeights), median(s.cameraHeights), p90(s.cameraHeights)))
                        }
                    }
                }
            }
            // 가정 점검: 앞뒤 이동(축척 변화), 카메라 기울기(서 있을 때 양 발목 높이 차)
            val ppms = truths.mapNotNull { it?.ppm }
            summary.append("\n[가정 점검]\n")
            summary.append("이미지↔3D 축척(px/m) 10%%·중앙·90%%: %.0f / %.0f / %.0f (차이가 크면 앞뒤로 움직인 것)\n".format(p10(ppms), median(ppms), p90(ppms)))
            val ankles = legs.map { it.ankle.y }
            summary.append("정답 발목 y 10%%·중앙·90%%: %.0f / %.0f / %.0f (바닥 높이 고정 가정의 흔들림)\n".format(p10(ankles), median(ankles), p90(ankles)))
            val both = truths.filterNotNull().filter { it.legs.size == 2 }.map { it.legs.getValue(Leg.LEFT).ankle.y - it.legs.getValue(Leg.RIGHT).ankle.y }
            summary.append("양 발목이 다 보인 프레임 ${both.size}개, 왼발−오른발 y 중앙값 %.1f px (0에서 멀면 카메라 기울기·한 발 듦)\n".format(median(both)))
        } finally {
            retriever.release()
            File(out, "shin.csv").writeText(csv.toString())
            File(out, "summary.txt").writeText(summary.toString())
        }
    }

    // ---------- 정답 ----------

    private fun truthPass(context: Context, retriever: MediaMetadataRetriever, count: Int) {
        val list = ArrayList<TruthFrame?>()
        val landmarker = landmarker(context)
        val extender = LimbExtender()
        var guide: LimbGuide? = null
        try {
            forEachFrame(retriever, count) { _, camera ->
                val w = camera.width
                val h = camera.height
                if (list.isEmpty()) LimbExtender.contentBox(pixels(camera, h), w, h).let { principalY = (it.top + it.bottom) / 2f }
                val padded = extender.extend(pixels(camera, h), w, h, guide)
                val result = landmarker.detectForVideo(BitmapImageBuilder(bitmap(padded)).build(), list.size * FRAME_MS)
                val raw = rawLandmarks(result, padded.width, padded.height)
                guide = limbGuideOf(result, raw)
                val byIndex = raw.associateBy { it.index }
                fun ok(i: Int) = byIndex[i]?.let { it.likelihood >= MIN && it.x in 0f..w.toFloat() && it.y in 0f..h.toFloat() } == true
                fun p(i: Int) = byIndex.getValue(i).let { P(it.x, it.y) }
                val legs = Leg.entries.filter { ok(it.hip) && ok(it.knee) && ok(it.ankle) }
                    .associateWith { LegTruth(p(it.hip), p(it.knee), p(it.ankle)) }
                    .filterValues { it.thigh > 20f && it.ankle.y > it.knee.y + 0.3f * it.thigh }
                val mask = guide?.mask
                val world = worldOf(result)
                list += TruthFrame(
                    legs,
                    legs.mapValues { (_, t) -> capture(padded, mask, t) },
                    legs.mapValues { (_, t) ->
                        val thighAngle = atan2(t.knee.y - t.hip.y, t.knee.x - t.hip.x)
                        val shinAngle = atan2(t.ankle.y - t.knee.y, t.ankle.x - t.knee.x)
                        Memory(wrap(shinAngle - thighAngle), dist(t.knee, t.ankle) / t.thigh)
                    },
                    if (world == null) emptyMap() else legs.mapValues { (leg, _) -> (world[leg.ankle] - world[leg.knee]).length },
                    world?.let { scaleFit(byIndex, it)?.ppm },
                )
            }
        } finally {
            landmarker.close()
        }
        truths = list
        lastSeen = Leg.entries.associateWith { leg ->
            var last = -1
            IntArray(list.size) { f -> if (list[f]?.legs?.containsKey(leg) == true) last = f; last }
        }
    }

    /** 정답 다리의 무릎→발목 좌표계 격자로 정강이·발 색과 사람 여부를 뜬다. */
    private fun capture(frame: PaddedFrame, mask: FloatArray?, t: LegTruth): Template {
        val shin = dist(t.knee, t.ankle)
        val dx = (t.ankle.x - t.knee.x) / shin
        val dy = (t.ankle.y - t.knee.y) / shin
        val colors = IntArray(GU * GV)
        val person = BooleanArray(GU * GV)
        for (i in 0 until GU) for (j in 0 until GV) {
            val u = i * GSTEP
            val v = -GV_HALF + j * GSTEP
            val x = (t.knee.x + (dx * u + dy * v) * shin).roundToInt()
            val y = (t.knee.y + (dy * u - dx * v) * shin).roundToInt()
            if (x !in 0 until frame.width || y !in 0 until frame.height) continue
            colors[i * GV + j] = frame.pixels[y * frame.width + x]
            person[i * GV + j] = mask != null && mask.size == frame.width * frame.height && mask[y * frame.width + x] >= 0.5f
        }
        return Template(t.thigh, shin, colors, person)
    }

    // ---------- 자른 단계 하나 ----------

    private inner class Run(context: Context, val method: Method, val cut: Int) {
        val landmarker = landmarker(context)
        val extender = LimbExtender()
        var guide: LimbGuide? = null
        var prev: Map<Int, RawLandmark> = emptyMap()
        var prevWorld: List<V3>? = null
        val lastTheta = HashMap<Leg, Float>()
        val rows = StringBuilder() // 이번 프레임 CSV 줄. 병렬로 돌므로 공용 csv에는 runCut이 방법 순서대로 옮긴다
        val standing = ArrayList<Pair<Int, Float>>() // E2: (프레임, 바닥 y) 똑바로 선 프레임 기록
        val thighLengths = ArrayList<Float>() // E3: 지금까지 본 3D 허벅지 길이(미터). 중앙값으로 잡음을 줄인다
        val heights = ArrayList<Pair<Int, Float>>() // E3: (프레임, 카메라 높이 Hc) 똑바로 선 프레임 기록
        val stats = Stats()

        /** 한 프레임을 보강해 넣고, 그린 그림(타일용)을 돌려준다. */
        fun step(f: Int, camera: Bitmap): Bitmap {
            val w = camera.width
            val crop = pixels(camera, cut)
            // 배경 줄에서 사람 자리를 지우는 마스크는 모든 방법에 준다. 관절은 현재 방식만 받아 다리를 직접 그린다
            val backgroundOnly = guide?.let { LimbGuide(it.width, it.height, it.mask, emptyMap()) }
            val frame = extender.extend(crop, w, cut, if (method == Method.CURRENT) guide else backgroundOnly)
            val box = LimbExtender.contentBox(crop, w, cut)
            val drawn = HashMap<Leg, P>()
            if (method != Method.NONE && method != Method.CURRENT) {
                for (leg in Leg.entries) drawLeg(f, leg, frame, box)?.let { drawn[leg] = it }
            }
            val bmp = bitmap(frame)
            val result = landmarker.detectForVideo(BitmapImageBuilder(bmp).build(), f * FRAME_MS)
            val raw = rawLandmarks(result, frame.width, frame.height)
            guide = limbGuideOf(result, raw)
            val byIndex = raw.associateBy { it.index }

            val truth = truths[f]
            val errs = HashMap<Leg, Float>()
            for (leg in Leg.entries) {
                val t = truth?.legs?.get(leg)
                val valid = t != null && t.knee.y < cut - 3 && t.ankle.y > cut + 0.1f * t.thigh
                if (!valid) {
                    rows.append("$f,$cut,${leg.short},${method.name},0,,,,\n")
                    continue
                }
                t!!
                stats.n++
                if (drawn.containsKey(leg)) stats.drawn++ // 배경만·현재는 0으로 남는다(현재는 안에서 그려 셀 수 없음)
                val a = byIndex[leg.ankle]
                val k = byIndex[leg.knee]
                val mpErr = a?.let { dist(P(it.x, it.y), t.ankle) / t.thigh }
                val kneeErr = k?.let { dist(P(it.x, it.y), t.knee) / t.thigh }
                val drawnErr = drawn[leg]?.let { dist(it, t.ankle) / t.thigh }
                mpErr?.let { stats.mpErr += it; errs[leg] = it }
                a?.let { stats.lik += it.likelihood }
                kneeErr?.let { stats.kneeErr += it }
                drawnErr?.let { stats.drawnErr += it }
                rows.append("$f,$cut,${leg.short},${method.name},1,${fmt(mpErr)},${fmt(a?.likelihood)},${fmt(kneeErr)},${fmt(drawnErr)}\n")
            }
            prev = byIndex
            prevWorld = worldOf(result)
            if (method.cameraFloor) prevWorld?.let { world ->
                Leg.entries.filter { (prev[it.knee]?.likelihood ?: 0f) >= MIN }.forEach { thighLengths += (world[it.knee] - world[it.hip]).length }
            }
            if (method == Method.E2 || method.cameraFloor) recordStanding(f)
            return annotate(bmp, truth, byIndex, drawn, errs)
        }

        /** E2: 이번 프레임에 똑바로 섰으면(3D 허벅지가 수직에서 15° 안, 무릎 확실) 바닥 y = 무릎 y + 축척 × 허벅지 3D 길이. 발목 정보는 쓰지 않는다. */
        private fun recordStanding(f: Int) {
            val world = prevWorld ?: return
            val scale = scaleFit(prev, world) ?: return
            val ls = if (thighLengths.isEmpty()) 0f else median(thighLengths) * method.shinRatio
            val floors = Leg.entries.map { leg ->
                val knee = prev[leg.knee]?.takeIf { it.likelihood >= MIN } ?: return
                val thigh = world[leg.knee] - world[leg.hip]
                val t = thigh.unit() ?: return
                if (t.y < cos(Math.toRadians(STAND_DEG)).toFloat()) return
                if (method == Method.E2) knee.y + scale.ppm * thigh.length * 1.0f
                else (knee.y + scale.ppm * ls - principalY) / scale.ppm // E3: 카메라 높이 Hc(미터)
            }
            if (method == Method.E2) {
                standing += f to floors.average().toFloat()
            } else if (ls > 0f) {
                val hc = floors.average().toFloat()
                heights += f to hc
                stats.cameraHeights += hc
            }
        }

        /** 직전 프레임 결과로 다리 하나를 여백에 그린다. 그린 발목 끝(없으면 null). */
        private fun drawLeg(f: Int, leg: Leg, frame: PaddedFrame, box: Padding): P? {
            // 앱의 연장처럼 신뢰도와 관계없이 직전 관절을 쓴다(잘린 무릎은 신뢰도가 자주 0.5 아래로 떨어진다)
            fun no(reason: String): P? { stats.reasons[reason] = (stats.reasons[reason] ?: 0) + 1; return null }
            val knee = prev[leg.knee] ?: return no("무릎없음")
            val hip = prev[leg.hip] ?: return no("엉덩이없음")
            val k = P(knee.x, knee.y)
            val hp = P(hip.x, hip.y)
            if (k.y >= box.bottom - 3 || k.y < box.top || k.x < box.left || k.x >= box.right) return no("무릎이 화면 밖")
            val thigh = dist(hp, k)
            if (thigh < 20f) return no("허벅지 짧음")
            val contour = guide?.mask?.takeIf { it.size == frame.width * frame.height }?.let { contour(it, frame.width, box, k, thigh) }
            val edgeY = box.bottom - 1f
            val edgeCenter = contour?.let { P((it.ls.last() + it.rs.last()) / 2f, edgeY) }
            val edgeWidth = contour?.let { c -> median(c.ys.indices.drop(c.ys.size / 2).map { (c.rs[it] - c.ls[it] + 1).toFloat() }) } ?: (0.35f * thigh)

            when (method) {
                Method.CONTOUR, Method.E4A, Method.E4B -> {
                    contour ?: return no("윤곽없음")
                    var o = edgeCenter!!
                    val d = if (contour.ys.size >= 4) {
                        val (al, bl) = LimbExtender.fitLine(contour.ys.indices.map { contour.ys[it].toFloat() to contour.ls[it].toFloat() })
                        val (ar, br) = LimbExtender.fitLine(contour.ys.indices.map { contour.ys[it].toFloat() to contour.rs[it].toFloat() })
                        o = P(((al + bl * edgeY) + (ar + br * edgeY)) / 2f, edgeY)
                        unit((bl + br) / 2f, 1f)
                    } else {
                        unit(o.x - k.x, o.y - k.y)
                    } ?: return no("방향없음")
                    if (method != Method.CONTOUR) {
                        // E4: C의 축을 E3 바닥 줄(카메라 높이)까지 늘린다. 무릎에서 축을 따라 잰 길이를 예상 정강이의 0.5~1.3배로 묶는다
                        val world = prevWorld ?: return no("3D없음")
                        val scale = scaleFit(prev, world) ?: return no("축척없음")
                        val (ls, yf) = e3Calibration(f, scale) ?: return no("보정없음")
                        if (d.y < 0.05f) return no("방향이 옆")
                        val expected = scale.ppm * ls
                        val kneeS = (k.x - o.x) * d.x + (k.y - o.y) * d.y // 축 위 무릎 위치(o 기준)
                        val floorS = (yf - o.y) / d.y
                        val endS = floorS.coerceIn(kneeS + 0.5f * expected, kneeS + 1.3f * expected)
                        if (endS != floorS) stats.reasons["길이 묶음"] = (stats.reasons["길이 묶음"] ?: 0) + 1
                        if (endS <= 0f) return no("바닥이 화면 안")
                        return band(frame, box, k, thigh, o, d, edgeWidth, endS) ?: no("띠 못그림")
                    }
                    return band(frame, box, k, thigh, o, d, edgeWidth, thigh * 1.0f - dist(k, o)) ?: no("띠 못그림")
                }
                Method.PREV_ANKLE -> {
                    val a = prev[leg.ankle] ?: return no("발목없음")
                    if (a.y <= box.bottom) return no("MP발목이 화면 안")
                    val o = edgeCenter ?: return no("윤곽없음")
                    val d = unit(a.x - o.x, a.y - o.y) ?: return no("방향없음")
                    val length = dist(k, P(a.x, a.y)).coerceIn(0.6f * thigh, 1.2f * thigh)
                    return band(frame, box, k, thigh, o, d, edgeWidth, length - dist(k, o)) ?: no("띠 못그림")
                }
                Method.TEMPORAL -> {
                    val src = memoryFrame(leg, f) ?: return no("기억없음")
                    val m = truths[src]!!.memory.getValue(leg)
                    val angle = atan2(k.y - hp.y, k.x - hp.x) + m.rel
                    val d = P(cos(angle), sin(angle))
                    if (d.y < 0.2f) return no("방향이 옆")
                    val o = edgeCenter ?: return no("윤곽없음") // 다리가 자른 선까지 이어질 때만(들어 올린 다리 등은 잘린 게 아니다)
                    return band(frame, box, k, thigh, o, d, edgeWidth, m.ratio * thigh - dist(k, o)) ?: no("띠 못그림")
                }
                Method.TEMPLATE -> {
                    if (contour == null) return no("윤곽없음")
                    val src = memoryFrame(leg, f) ?: return no("기억없음")
                    return paste(frame, box, k, thigh, truths[src]!!.templates.getValue(leg)) ?: no("맞는 각도 없음")
                }
                Method.E1, Method.E2, Method.E3, Method.E3B -> {
                    val world = prevWorld ?: return no("3D없음")
                    val scale = scaleFit(prev, world) ?: return no("축척없음")
                    val o = edgeCenter ?: return no("윤곽없음")
                    val thighW = world[leg.knee] - world[leg.hip]
                    val t = thighW.unit() ?: return no("방향없음")
                    // 무릎 경첩 평면: 허벅지 방향 t와 몸 앞 방향 f. 정강이는 그 평면에서 뒤로 θ만큼 접힌다
                    val r = world[24] - world[23]
                    val f0 = (r cross V3(0f, -1f, 0f)).unit() ?: return no("방향없음")
                    val centre = (world[23] + world[24]) * 0.5f
                    val fw = if ((f0 dot (world[0] - centre)) < 0f) -f0 else f0
                    val back = (-fw - t * ((-fw) dot t)).unit() ?: return no("방향없음")
                    val (ls, yf) = when (method) {
                        Method.E1 -> e1Calibration(f)
                        Method.E2 -> e2Calibration(f, thighW.length)
                        else -> e3Calibration(f, scale)
                    } ?: return no("보정없음")
                    fun shin(deg: Float): V3 {
                        val th = Math.toRadians(deg.toDouble())
                        return t * cos(th).toFloat() + back * sin(th).toFloat()
                    }
                    fun g(deg: Float) = k.y + scale.ppm * ls * shin(deg).y - yf
                    // 0°~150°를 1°씩 훑어 바닥 높이에 닿는 각도(부호가 바뀌는 곳)를 찾는다
                    val roots = ArrayList<Float>()
                    for (deg in 0 until 150) {
                        val a = g(deg.toFloat())
                        val b = g(deg + 1f)
                        if (a == 0f || (a < 0f) != (b < 0f)) roots += deg + a / (a - b)
                    }
                    val theta = if (roots.isNotEmpty()) {
                        stats.rootFound++
                        val last = lastTheta[leg]
                        if (last == null) roots.first() else roots.minByOrNull { abs(it - last) }!!
                    } else {
                        stats.rootFallback++
                        (0..150).minByOrNull { abs(g(it.toFloat())) }!!.toFloat()
                    }
                    lastTheta[leg] = theta
                    stats.thetas += theta
                    val s = shin(theta)
                    val ankle = P(k.x + scale.ppm * ls * s.x, k.y + scale.ppm * ls * s.y)
                    if (ankle.y <= box.bottom) return no("E발목이 화면 안")
                    val d = unit(ankle.x - o.x, ankle.y - o.y) ?: return no("방향없음")
                    return band(frame, box, k, thigh, o, d, edgeWidth, dist(o, ankle)) ?: no("띠 못그림")
                }
                else -> return null
            }
        }

        /** E1: 0.5초 전까지의 정답 프레임으로 3D 정강이 길이와 바닥(발목) y의 중앙값. */
        private fun e1Calibration(f: Int): Pair<Float, Float>? {
            val until = f - MEMORY_GAP
            if (until < 0) return null
            e1Cache[until]?.let { return it }
            val past = truths.subList(0, until + 1).filterNotNull()
            val lengths = past.flatMap { it.shinW.values }
            val floors = past.flatMap { tf -> tf.legs.values.map { it.ankle.y } }
            if (lengths.isEmpty() || floors.isEmpty()) return null
            return (median(lengths) to median(floors)).also { e1Cache[until] = it }
        }

        /** E2: 정강이 = 3D 허벅지 길이 × 1.0, 바닥 = 0.5초 전까지 가장 최근 똑바로 선 프레임의 값. */
        private fun e2Calibration(f: Int, thighLength: Float): Pair<Float, Float>? {
            val floor = standing.lastOrNull { it.first <= f - MEMORY_GAP }?.second ?: return null
            return (thighLength * 1.0f) to floor
        }

        /**
         * E3: 바닥을 고정된 줄 대신 카메라 높이로 정한다. 카메라가 수평이면 바닥 y = 주점 y + 축척 × Hc 이므로
         * 사람이 앞뒤로 움직여 축척이 바뀌어도 바닥 줄이 따라 움직인다. Hc는 0.5초 전까지 똑바로 선 프레임들의 중앙값,
         * 정강이 길이는 지금까지 본 3D 허벅지 길이 중앙값 × 1.0. 발목 정보는 쓰지 않는다.
         */
        private fun e3Calibration(f: Int, scale: Scale): Pair<Float, Float>? {
            if (thighLengths.isEmpty()) return null
            val hcs = heights.filter { it.first <= f - MEMORY_GAP }.map { it.second }
            if (hcs.isEmpty()) return null
            return median(thighLengths) * method.shinRatio to principalY + scale.ppm * median(hcs)
        }

        fun close() = landmarker.close()
    }

    private val e1Cache = java.util.concurrent.ConcurrentHashMap<Int, Pair<Float, Float>>()

    private fun worldOf(result: com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarkerResult): List<V3>? =
        result.worldLandmarks().firstOrNull()?.takeIf { it.size >= 33 }?.map { V3(it.x(), it.y(), it.z()) }

    /** 어깨·엉덩이·무릎 중 확실한 관절로 이미지 = c + ppm × (월드 x, y)를 최소제곱으로 맞춘다. */
    private fun scaleFit(raw: Map<Int, RawLandmark>, world: List<V3>): Scale? {
        val joints = listOf(11, 12, 23, 24, 25, 26).filter { (raw[it]?.likelihood ?: 0f) >= MIN }
        if (joints.size < 3) return null
        val ix = joints.map { raw.getValue(it).x }
        val iy = joints.map { raw.getValue(it).y }
        val wx = joints.map { world[it].x }
        val wy = joints.map { world[it].y }
        val mix = ix.average().toFloat()
        val miy = iy.average().toFloat()
        val mwx = wx.average().toFloat()
        val mwy = wy.average().toFloat()
        var num = 0f
        var den = 0f
        for (i in joints.indices) {
            num += (ix[i] - mix) * (wx[i] - mwx) + (iy[i] - miy) * (wy[i] - mwy)
            den += (wx[i] - mwx) * (wx[i] - mwx) + (wy[i] - mwy) * (wy[i] - mwy)
        }
        if (den < 1e-6f) return null
        val ppm = num / den
        if (ppm <= 0f) return null
        return Scale(ppm, mix - ppm * mwx, miy - ppm * mwy)
    }

    private fun memoryFrame(leg: Leg, f: Int): Int? = (f - MEMORY_GAP).takeIf { it >= 0 }?.let { lastSeen.getValue(leg)[it] }?.takeIf { it >= 0 }

    private fun runCut(context: Context, retriever: MediaMetadataRetriever, count: Int, cut: Int, r: Float, out: File): Map<Method, Stats> {
        val runs = methods.map { Run(context, it, cut) }
        val video = PoseInputRecorder(File(out, "shin_$r"))
        // 방법마다 랜드마커·상태가 따로라 한 프레임을 방법별로 동시에 돌린다. 프레임은 차례로, 타일·CSV는 방법 순서대로 모은다
        val pool = if (parallel) Executors.newFixedThreadPool(runs.size) else null
        try {
            forEachFrame(retriever, count, offset = 0) { f, camera ->
                val tiles = if (pool == null) runs.map { it.step(f, camera) }
                else runs.map { run -> pool.submit(Callable { run.step(f, camera) }) }.map { it.get() }
                runs.forEach { csv.append(it.rows); it.rows.setLength(0) }
                video.record(grid(tiles, runs.map { it.method.label }, f, r))
            }
        } finally {
            video.close()
            pool?.shutdown()
            runs.forEach { it.close() }
        }
        return runs.associate { it.method to it.stats }
    }

    // ---------- 그리기 ----------

    /** 무릎 아래 직전 마스크에서 행마다 다리 구간을 찾는다. 화면 끝까지 이어지지 않으면 null. */
    private fun contour(mask: FloatArray, width: Int, box: Padding, k: P, thigh: Float): Contour? {
        val ys = ArrayList<Int>()
        val ls = ArrayList<Int>()
        val rs = ArrayList<Int>()
        val limit = (0.6f * thigh).toInt()
        var cx = k.x.roundToInt()
        for (y in max(box.top, (k.y + 0.15f * thigh).toInt()) until box.bottom) {
            fun person(x: Int) = x >= box.left && x < box.right && mask[y * width + x] >= 0.5f
            val seed = (0..8).flatMap { listOf(cx + it, cx - it) }.firstOrNull(::person) ?: continue
            var l = seed
            var r = seed
            while (seed - l < limit && person(l - 1)) l--
            while (r - seed < limit && person(r + 1)) r++
            if (r - l >= limit) continue // 다른 다리·몸통과 붙은 줄
            ys += y; ls += l; rs += r
            cx = (l + r) / 2
        }
        if (ys.isEmpty() || ys.last() < box.bottom - 3) return null
        return Contour(ys, ls, rs)
    }

    /** 여백(실제 화면 아래)에 O에서 d 방향으로 endS 길이, 일정 두께 띠를 칠한다. 색은 화면 끝 3픽셀 위 줄에서 같은 두께 위치. */
    private fun band(frame: PaddedFrame, box: Padding, k: P, thigh: Float, o: P, d: P, edgeWidth: Float, endS: Float): P? {
        if (d.y < 0.2f || endS <= 0f) return null
        if (abs(o.x - k.x) > 0.6f * thigh) return null // 화면 끝 시작점이 무릎에서 멀면(다른 물체를 잡음) 그리지 않는다
        val w = frame.width
        val half = edgeWidth * d.y / 2f
        val src = max(box.top, box.bottom - 3)
        val axisAtSrc = o.x + d.x / d.y * (src - o.y)
        for (y in box.bottom until frame.height) for (x in 0 until w) {
            val rx = x - o.x
            val ry = y - o.y
            val s = rx * d.x + ry * d.y
            if (s < 0f || s > endS) continue
            val t = rx * d.y - ry * d.x
            if (abs(t) > half) continue
            val sx = (axisAtSrc + t / d.y).roundToInt().coerceIn(box.left, box.right - 1)
            frame.pixels[y * w + x] = frame.pixels[src * w + sx]
        }
        return P(o.x + d.x * endS, o.y + d.y * endS)
    }

    /** 템플릿을 무릎에 붙여 보이는 부분과 색 오차가 가장 작은 각도·배율을 찾아 여백에 붙인다. */
    private fun paste(frame: PaddedFrame, box: Padding, k: P, thigh: Float, t: Template): P? {
        val w = frame.width
        val base = t.shin * thigh / t.thigh
        var best = Float.MAX_VALUE
        var bestD: P? = null
        var bestL = 0f
        for (deg in 12..168 step 3) {
            val d = P(cos(Math.toRadians(deg.toDouble())).toFloat(), sin(Math.toRadians(deg.toDouble())).toFloat())
            for (scale in SCALES) {
                val length = base * scale
                if (k.y + d.y * length <= box.bottom + 2) continue // 발목 끝은 늘 자른 선 아래여야 한다
                var sum = 0f
                var n = 0
                for (i in 0 until GU step 2) for (j in 0 until GV step 2) {
                    if (!t.person[i * GV + j]) continue
                    val u = i * GSTEP
                    val v = -GV_HALF + j * GSTEP
                    val x = (k.x + (d.x * u + d.y * v) * length).roundToInt()
                    val y = (k.y + (d.y * u - d.x * v) * length).roundToInt()
                    if (x < box.left || x >= box.right || y < box.top || y >= box.bottom) continue
                    sum += colorDiff(frame.pixels[y * w + x], t.colors[i * GV + j])
                    n++
                }
                if (n < 8) continue
                if (sum / n < best) { best = sum / n; bestD = d; bestL = length }
            }
        }
        val d = bestD ?: return null
        val bottom = min(frame.height, (k.y + 1.4f * bestL).toInt() + 1)
        for (y in box.bottom until bottom) for (x in 0 until w) {
            val rx = x - k.x
            val ry = y - k.y
            val u = (rx * d.x + ry * d.y) / bestL
            val v = (rx * d.y - ry * d.x) / bestL
            if (u < 0f || u > GU_MAX || v < -GV_HALF || v > GV_HALF) continue
            val i = (u / GSTEP).roundToInt().coerceIn(0, GU - 1)
            val j = ((v + GV_HALF) / GSTEP).roundToInt().coerceIn(0, GV - 1)
            if (t.person[i * GV + j]) frame.pixels[y * w + x] = t.colors[i * GV + j]
        }
        return P(k.x + d.x * bestL, k.y + d.y * bestL)
    }

    private fun annotate(bmp: Bitmap, truth: TruthFrame?, raw: Map<Int, RawLandmark>, drawn: Map<Leg, P>, errs: Map<Leg, Float>): Bitmap {
        val out = bmp.copy(Bitmap.Config.ARGB_8888, true)
        val c = Canvas(out)
        for (leg in Leg.entries) {
            truth?.legs?.get(leg)?.let { t ->
                c.drawCircle(t.knee.x, t.knee.y, 10f, TRUTH)
                c.drawCircle(t.ankle.x, t.ankle.y, 12f, TRUTH)
            }
            val k = raw[leg.knee]
            val a = raw[leg.ankle]
            if (k != null && a != null) {
                c.drawLine(k.x, k.y, a.x, a.y, MP)
                c.drawCircle(a.x, a.y, 7f, MP)
            }
            drawn[leg]?.let { c.drawCircle(it.x, it.y, 8f, DRAWN) }
        }
        val parts = Leg.entries.map { leg ->
            when {
                errs[leg] != null -> "${leg.short} %.2f".format(errs[leg])
                truth?.legs?.containsKey(leg) == true -> "${leg.short} 채점제외"
                else -> "${leg.short} 정답없음"
            }
        }
        val text = if (parts.all { it.endsWith("정답없음") }) "정답 없음(채점 제외)" else parts.joinToString("  ")
        c.drawText(text, 10f, out.height - 16f, LABEL)
        return out
    }

    private fun grid(tiles: List<Bitmap>, labels: List<String>, f: Int, r: Float): Bitmap {
        val tw = tiles[0].width / 2
        val th = tiles[0].height / 2
        val cols = if (tiles.size <= 6) 3 else 4
        val rows = (tiles.size + cols - 1) / cols
        val out = Bitmap.createBitmap(tw * cols, th * rows + LEGEND_H, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(Color.BLACK) // 투명이면 인코더에 앞 프레임 글자가 남아 겹친다
        tiles.forEachIndexed { i, tile ->
            val x = (i % cols) * tw
            val y = (i / cols) * th
            c.drawBitmap(tile, null, Rect(x, y, x + tw, y + th), null)
            c.drawText(labels[i], x + 6f, y + 24f, TITLE)
        }
        // 자른 곳(원래 화면 끝) 노란 선: 타일마다 같은 높이
        val cutRow = FramePadding.originalHeight(tiles[0].height) / 2f
        for (row in 0 until rows) c.drawLine(0f, row * th + cutRow, out.width.toFloat(), row * th + cutRow, CUT)
        c.drawText("frame $f   r=$r   노랑 선 = 자른 곳", 8f, out.height - LEGEND_H + 24f, SMALL)
        c.drawText("초록 원 = 정답 무릎·발목   자홍 = MediaPipe 무릎→발목", 8f, out.height - LEGEND_H + 52f, SMALL)
        c.drawText("하늘 점 = 방법이 그린 발목 끝", 8f, out.height - LEGEND_H + 80f, SMALL)
        return out
    }

    // ---------- 공통 ----------

    private fun forEachFrame(retriever: MediaMetadataRetriever, count: Int, offset: Int = 0, block: (Int, Bitmap) -> Unit) {
        for (start in offset until count step BATCH) {
            retriever.getFramesAtIndex(start, minOf(BATCH, count - start)).forEachIndexed { i, camera -> block(start + i, camera) }
        }
    }

    private fun pixels(camera: Bitmap, rows: Int) =
        IntArray(camera.width * rows).also { camera.getPixels(it, 0, camera.width, 0, 0, camera.width, rows) }

    private fun bitmap(frame: PaddedFrame) = Bitmap.createBitmap(frame.pixels, frame.width, frame.height, Bitmap.Config.ARGB_8888)

    private fun landmarker(context: Context) = PoseLandmarker.createFromOptions(
        context,
        PoseLandmarker.PoseLandmarkerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath("pose_landmarker_full.task").build())
            .setRunningMode(RunningMode.VIDEO)
            .setNumPoses(1)
            .setOutputSegmentationMasks(true)
            .build(),
    )

    private companion object {
        const val BATCH = 30
        const val FRAME_MS = 33L
        const val MIN = 0.5f
        const val MEMORY_GAP = 15
        const val STAND_DEG = 15.0
        const val LEGEND_H = 90
        val CUT_RATIOS = listOf(0.3f, 0.6f)
        val SCALES = listOf(0.85f, 1.0f, 1.15f)

        const val GSTEP = 0.025f
        const val GU_MAX = 1.3f
        const val GV_HALF = 0.35f
        val GU = (GU_MAX / GSTEP).roundToInt() + 1
        val GV = (2 * GV_HALF / GSTEP).roundToInt() + 1

        fun stroke(c: Int, w: Float, fill: Boolean = false) = Paint().apply {
            color = c; strokeWidth = w; isAntiAlias = true; style = if (fill) Paint.Style.FILL else Paint.Style.STROKE
        }
        val TRUTH = stroke(Color.GREEN, 4f)
        val MP = stroke(Color.MAGENTA, 5f, fill = true)
        val DRAWN = stroke(Color.CYAN, 4f, fill = true)
        val CUT = stroke(Color.YELLOW, 2f)
        val LABEL = Paint().apply { color = Color.WHITE; textSize = 34f; isAntiAlias = true; setShadowLayer(4f, 0f, 0f, Color.BLACK) }
        val TITLE = Paint().apply { color = Color.WHITE; textSize = 22f; isAntiAlias = true; setShadowLayer(3f, 0f, 0f, Color.BLACK) }
        val SMALL = Paint().apply { color = Color.WHITE; textSize = 22f; isAntiAlias = true }

        fun dist(a: P, b: P) = hypot(a.x - b.x, a.y - b.y)
        fun unit(x: Float, y: Float): P? = hypot(x, y).takeIf { it > 1e-3f }?.let { P(x / it, y / it) }
        fun wrap(a: Float): Float {
            var v = a
            while (v > Math.PI) v -= (2 * Math.PI).toFloat()
            while (v < -Math.PI) v += (2 * Math.PI).toFloat()
            return v
        }
        fun median(v: List<Float>): Float = if (v.isEmpty()) Float.NaN else v.sorted()[v.size / 2]
        fun p10(v: List<Float>): Float = if (v.isEmpty()) Float.NaN else v.sorted()[v.size / 10]
        fun p90(v: List<Float>): Float = if (v.isEmpty()) Float.NaN else v.sorted()[min(v.size - 1, v.size * 9 / 10)]
        fun pct(n: Int, total: Int) = if (total == 0) 0f else 100f * n / total
        fun fmt(v: Float?) = v?.let { "%.4f".format(it) } ?: ""
        fun colorDiff(a: Int, b: Int): Float =
            (abs((a shr 16 and 0xFF) - (b shr 16 and 0xFF)) + abs((a shr 8 and 0xFF) - (b shr 8 and 0xFF)) + abs((a and 0xFF) - (b and 0xFF))) / (3f * 255f)
    }
}
