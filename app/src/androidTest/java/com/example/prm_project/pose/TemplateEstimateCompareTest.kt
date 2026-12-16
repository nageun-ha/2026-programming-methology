package com.example.prm_project.pose

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaMetadataRetriever
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import java.io.File
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 측정용 실험: 손목·발목을 못 믿을 때 쓸 추정 방법 비교. 판정 기준이 아니다.
 *
 * MediaPipe가 손목·발목까지 확실히 잡은 프레임에서 그 점을 모르는 척 추정하고, MediaPipe 값과의 거리를 잰다.
 * 거리는 위팔·허벅지 길이 대비 비율이다(사람 크기와 무관하게).
 * - straight: 위팔·허벅지 방향 그대로 같은 길이만큼 잇기(지금 [AnkleEstimate])
 * - color: 예전에 확실히 잡힌 아래팔·정강이 이미지(템플릿)를 팔꿈치·무릎에 붙여 돌려 보며 색 오차가 가장 작은 각도·길이
 * - color+mask: 같은 탐색에서 색 오차 + 사람 영역 마스크 오차가 가장 작은 것
 * 템플릿은 최소 [GAPS] 프레임 전 것만 쓴다(신뢰도가 낮은 구간이 그만큼 이어진 상황).
 *
 * 출력: `files/replay/template_compare.txt`, 영상 `files/replay/template_video/`([annotate] 참고)
 */
@RunWith(AndroidJUnit4::class)
class TemplateEstimateCompareTest {

    private enum class Limb(val root: Int, val joint: Int, val tip: Int, val kind: String) {
        LEFT_ARM(11, 13, 15, "arm"), RIGHT_ARM(12, 14, 16, "arm"), LEFT_LEG(23, 25, 27, "leg"), RIGHT_LEG(24, 26, 28, "leg"),
    }

    /** 관절→끝 구간을 축 기준 격자로 뜬 그림. 길이 단위는 그 구간 길이다. */
    private class Template(val frame: Int, val rootLength: Float, val length: Float, val colors: IntArray, val mask: FloatArray)

    private class Image(val pixels: IntArray, val mask: FloatArray?, val width: Int, val height: Int) {
        fun color(x: Float, y: Float): Int? {
            val ix = x.roundToInt()
            val iy = y.roundToInt()
            return if (ix in 0 until width && iy in 0 until height) pixels[iy * width + ix] else null
        }

        fun mask(x: Float, y: Float): Float? {
            val ix = x.roundToInt()
            val iy = y.roundToInt()
            return if (mask != null && ix in 0 until width && iy in 0 until height) mask[iy * width + ix] else null
        }
    }

    private val errors = HashMap<String, MutableList<Float>>() // "leg/color/15" → 오차 비율들
    private var wins = HashMap<String, Int>() // 템플릿이 straight보다 가까웠던 횟수

    @Test
    fun compareEstimates() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val input = File(context.getExternalFilesDir(null), "pose_camera").listFiles()?.maxByOrNull { it.lastModified() }
        assumeTrue("no camera recording", input != null)

        val landmarker = PoseLandmarker.createFromOptions(
            context,
            PoseLandmarker.PoseLandmarkerOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetPath("pose_landmarker_full.task").build())
                .setRunningMode(RunningMode.VIDEO)
                .setNumPoses(1)
                .setOutputSegmentationMasks(true)
                .build(),
        )
        val history = Limb.entries.associateWith { ArrayList<Template>() }
        var usable = 0 // 관절은 믿을 만한데 끝(손목·발목)이 화면 안에서 못 믿을 만한 경우: 실제로 추정이 쓰일 자리
        val video = PoseInputRecorder(File(context.filesDir, "replay/template_video"))
        val retriever = MediaMetadataRetriever().apply { setDataSource(input!!.path) }
        try {
            val extender = LimbExtender()
            var guide: LimbGuide? = null
            val count = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)!!.toInt()
            for (start in 0 until count step BATCH) {
                retriever.getFramesAtIndex(start, minOf(BATCH, count - start)).forEachIndexed { offset, camera ->
                    val f = start + offset
                    val source = IntArray(camera.width * camera.height).also { camera.getPixels(it, 0, camera.width, 0, 0, camera.width, camera.height) }
                    val padded = extender.extend(source, camera.width, camera.height, guide)
                    val bitmap = Bitmap.createBitmap(padded.pixels, padded.width, padded.height, Bitmap.Config.ARGB_8888)
                    val result = landmarker.detectForVideo(BitmapImageBuilder(bitmap).build(), f * FRAME_MS)
                    val raw = rawLandmarks(result, padded.width, padded.height).associateBy { it.index }
                    guide = limbGuideOf(result, raw.values.toList())
                    val image = Image(padded.pixels, guide?.mask, padded.width, padded.height)
                    val marks = ArrayList<Mark>()

                    fun ok(i: Int) = raw[i]?.let { it.likelihood >= MIN && it.x in 0f..camera.width.toFloat() && it.y in 0f..camera.height.toFloat() } == true
                    for (limb in Limb.entries) {
                        if (!ok(limb.root) || !ok(limb.joint)) continue
                        val r = raw.getValue(limb.root)
                        val j = raw.getValue(limb.joint)
                        val rootLength = hypot(j.x - r.x, j.y - r.y)
                        if (rootLength < 10f) continue
                        val sx = j.x + (j.x - r.x) * AnkleEstimate.SHIN_TO_THIGH
                        val sy = j.y + (j.y - r.y) * AnkleEstimate.SHIN_TO_THIGH
                        if (!ok(limb.tip)) {
                            if (raw[limb.tip]?.let { it.y <= camera.height } == true) {
                                usable++
                                // 실제로 쓰일 자리: 정답 없이 가장 최근 템플릿으로 추정만 그린다
                                history.getValue(limb).lastOrNull()?.let { template ->
                                    val (color, both) = search(image, j.x, j.y, rootLength, template)
                                    marks += Mark(j.x, j.y, null, sx to sy, color, both, f - template.frame)
                                }
                            }
                            continue
                        }
                        val t = raw.getValue(limb.tip)

                        val straight = hypot(sx - t.x, sy - t.y) / rootLength
                        add("${limb.kind}/straight", straight)
                        for (gap in GAPS) {
                            val template = history.getValue(limb).lastOrNull { it.frame <= f - gap } ?: continue
                            val (color, both) = search(image, j.x, j.y, rootLength, template)
                            val ce = hypot(color.first - t.x, color.second - t.y) / rootLength
                            val be = hypot(both.first - t.x, both.second - t.y) / rootLength
                            add("${limb.kind}/straight@$gap", straight) // 같은 프레임 집합에서 비교하려고 따로 센다
                            add("${limb.kind}/color@$gap", ce)
                            add("${limb.kind}/color+mask@$gap", be)
                            if (ce < straight) wins["${limb.kind}/color@$gap"] = (wins["${limb.kind}/color@$gap"] ?: 0) + 1
                            if (be < straight) wins["${limb.kind}/color+mask@$gap"] = (wins["${limb.kind}/color+mask@$gap"] ?: 0) + 1
                            if (gap == VIDEO_GAP) marks += Mark(j.x, j.y, t.x to t.y, sx to sy, color, both, f - template.frame)
                        }
                        history.getValue(limb) += capture(image, f, j.x, j.y, t.x, t.y, rootLength)
                    }
                    video.record(annotate(bitmap, guide?.mask, marks))
                }
            }
        } finally {
            video.close()
            retriever.release()
            landmarker.close()
        }

        val lines = mutableListOf("오차 = 추정점과 MediaPipe 손목·발목 거리 / 위팔·허벅지 길이 (낮을수록 좋음)")
        lines += "추정이 실제로 쓰일 자리(관절은 확실, 끝은 화면 안인데 불확실): $usable"
        for (kind in listOf("arm", "leg")) {
            lines += "[$kind] straight(전체): ${stats(errors["$kind/straight"])}"
            for (gap in GAPS) {
                val n = errors["$kind/color@$gap"]?.size ?: 0
                lines += "[$kind] 템플릿 $gap 프레임 전 (n=$n)"
                lines += "   straight   : ${stats(errors["$kind/straight@$gap"])}"
                lines += "   color      : ${stats(errors["$kind/color@$gap"])}  straight보다 가까움 ${pct(wins["$kind/color@$gap"], n)}"
                lines += "   color+mask : ${stats(errors["$kind/color+mask@$gap"])}  straight보다 가까움 ${pct(wins["$kind/color+mask@$gap"], n)}"
            }
        }
        File(context.filesDir, "replay").apply { mkdirs() }.let { File(it, "template_compare.txt").writeText(lines.joinToString("\n") + "\n") }
    }

    /** 영상에 그릴 한 팔다리의 추정들. [truth]가 null이면 MediaPipe가 못 믿는 프레임(실제로 쓰일 자리)이다. */
    private class Mark(
        val jx: Float, val jy: Float, val truth: Pair<Float, Float>?, val straight: Pair<Float, Float>,
        val color: Pair<Float, Float>, val both: Pair<Float, Float>, val age: Int,
    )

    /**
     * 영상 한 장: 사람 영역 마스크(실루엣)를 파랗게 깔고, 팔꿈치·무릎에서 각 추정 끝점까지 선을 긋는다.
     * 초록 = MediaPipe(정답), 하늘색 = 직선 잇기, 노랑 = 템플릿(색), 자홍 = 템플릿(색+실루엣).
     */
    private fun annotate(bitmap: Bitmap, mask: FloatArray?, marks: List<Mark>): Bitmap {
        val out = bitmap.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(out)
        if (mask != null && mask.size == out.width * out.height) {
            val tint = IntArray(mask.size) { if (mask[it] >= 0.5f) SILHOUETTE else 0 }
            canvas.drawBitmap(Bitmap.createBitmap(tint, out.width, out.height, Bitmap.Config.ARGB_8888), 0f, 0f, null)
        }
        fun line(m: Mark, p: Pair<Float, Float>, paint: Paint) {
            canvas.drawLine(m.jx, m.jy, p.first, p.second, paint)
            canvas.drawCircle(p.first, p.second, 7f, paint)
        }
        for (m in marks) {
            m.truth?.let { line(m, it, TRUTH) }
            line(m, m.straight, STRAIGHT)
            line(m, m.color, COLOR)
            line(m, m.both, BOTH)
            canvas.drawText(if (m.truth == null) "정답 없음, ${m.age}f 전 템플릿" else "${m.age}f 전 템플릿", m.jx + 10f, m.jy - 10f, LABEL)
        }
        canvas.drawText("초록 MediaPipe  하늘 직선  노랑 템플릿(색)  자홍 템플릿(색+실루엣)", 10f, 30f, LABEL)
        return out
    }

    private fun capture(image: Image, frame: Int, jx: Float, jy: Float, tx: Float, ty: Float, rootLength: Float): Template {
        val length = hypot(tx - jx, ty - jy)
        val dx = (tx - jx) / length
        val dy = (ty - jy) / length
        val colors = IntArray(U * V)
        val mask = FloatArray(U * V)
        grid { k, u, v ->
            val x = jx + (dx * u - dy * v) * length
            val y = jy + (dy * u + dx * v) * length
            colors[k] = image.color(x, y) ?: 0
            mask[k] = image.mask(x, y) ?: 0f
        }
        return Template(frame, rootLength, length, colors, mask)
    }

    /** 템플릿을 관절에 붙여 각도·길이를 바꿔 가며 가장 오차가 작은 끝점: (색만, 색+마스크) */
    private fun search(image: Image, jx: Float, jy: Float, rootLength: Float, template: Template): Pair<Pair<Float, Float>, Pair<Float, Float>> {
        var bestColor = Float.MAX_VALUE
        var bestBoth = Float.MAX_VALUE
        var colorTip = jx to jy
        var bothTip = jx to jy
        val base = template.length * rootLength / template.rootLength // 멀어지거나 가까워진 만큼 길이를 맞춘다
        for (a in 0 until 360 step ANGLE_STEP) {
            val dx = cos(Math.toRadians(a.toDouble())).toFloat()
            val dy = sin(Math.toRadians(a.toDouble())).toFloat()
            for (scale in SCALES) {
                val length = base * scale
                var colorSum = 0f
                var colorN = 0
                var maskSum = 0f
                grid { k, u, v ->
                    val x = jx + (dx * u - dy * v) * length
                    val y = jy + (dy * u + dx * v) * length
                    val limbPixel = template.mask[k] >= 0.5f
                    val c = image.color(x, y)
                    if (limbPixel) {
                        colorSum += if (c == null) 1f else colorDiff(c, template.colors[k])
                        colorN++
                    }
                    maskSum += abs((image.mask(x, y) ?: 0f) - template.mask[k])
                }
                if (colorN == 0) continue
                val color = colorSum / colorN
                val both = color + maskSum / (U * V)
                if (color < bestColor) { bestColor = color; colorTip = (jx + dx * length) to (jy + dy * length) }
                if (both < bestBoth) { bestBoth = both; bothTip = (jx + dx * length) to (jy + dy * length) }
            }
        }
        return colorTip to bothTip
    }

    /** 축 방향 u(0~1, 끝까지), 수직 v(±[HALF_WIDTH]) 격자. 단위는 구간 길이. */
    private inline fun grid(block: (k: Int, u: Float, v: Float) -> Unit) {
        for (i in 0 until U) for (j in 0 until V) {
            block(i * V + j, (i + 1f) / U, (j - (V - 1) / 2f) / ((V - 1) / 2f) * HALF_WIDTH)
        }
    }

    private fun colorDiff(a: Int, b: Int): Float =
        (abs((a shr 16 and 0xFF) - (b shr 16 and 0xFF)) + abs((a shr 8 and 0xFF) - (b shr 8 and 0xFF)) + abs((a and 0xFF) - (b and 0xFF))) / (3f * 255f)

    private fun add(key: String, value: Float) {
        errors.getOrPut(key) { ArrayList() } += value
    }

    private fun stats(values: List<Float>?): String {
        if (values.isNullOrEmpty()) return "없음"
        val s = values.sorted()
        return "중앙값 %.2f  평균 %.2f  90%% %.2f".format(s[s.size / 2], s.average(), s[(s.size * 9 / 10).coerceAtMost(s.size - 1)])
    }

    private fun pct(n: Int?, total: Int) = if (total == 0) "-" else "%.0f%%".format(100f * (n ?: 0) / total)

    private companion object {
        const val BATCH = 30
        const val FRAME_MS = 33L
        const val MIN = 0.5f
        val GAPS = listOf(1, 15, 30)
        const val VIDEO_GAP = 15 // 정답 있는 프레임은 0.5초 전 템플릿으로 그린다
        const val SILHOUETTE = 0x553399FF
        fun stroke(c: Int, w: Float) = Paint().apply { color = c; strokeWidth = w; isAntiAlias = true }
        val TRUTH = stroke(Color.GREEN, 9f)
        val STRAIGHT = stroke(Color.CYAN, 4f)
        val COLOR = stroke(Color.YELLOW, 4f)
        val BOTH = stroke(Color.MAGENTA, 4f)
        val LABEL = Paint().apply { color = Color.WHITE; textSize = 22f; isAntiAlias = true; setShadowLayer(3f, 0f, 0f, Color.BLACK) }
        const val U = 16
        const val V = 9
        const val HALF_WIDTH = 0.2f
        const val ANGLE_STEP = 5
        val SCALES = listOf(0.6f, 0.7f, 0.8f, 0.9f, 1.0f, 1.1f, 1.2f)
    }
}
