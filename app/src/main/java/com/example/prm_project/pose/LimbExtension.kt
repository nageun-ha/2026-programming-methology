package com.example.prm_project.pose

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 직전 프레임 MediaPipe 결과로 얻은 팔다리 연장 단서. 좌표와 마스크는 여백을 붙인(MediaPipe에 넣은) 이미지 픽셀 기준이다.
 *
 * @property mask 사람일 확률(0~1), `y * width + x` 순서
 * @property joints BlazePose 번호 → 픽셀 좌표 (x, y)
 */
internal class LimbGuide(val width: Int, val height: Int, val mask: FloatArray, val joints: Map<Int, Pair<Float, Float>>)

/** 늘릴 수 있는 팔다리. [joint](팔꿈치·무릎)부터 [tip](손목·발목) 쪽으로 늘리고, [root]→[joint] 길이가 상한이다. */
internal enum class Limb(val root: Int, val joint: Int, val tip: Int) {
    LEFT_ARM(11, 13, 15), RIGHT_ARM(12, 14, 16), LEFT_LEG(23, 25, 27), RIGHT_LEG(24, 26, 28),
}

/** 여백을 붙인 그림과, 원래 이미지가 놓인 자리. */
internal class PaddedFrame(val pixels: IntArray, val width: Int, val height: Int, val padding: Padding)

/**
 * 카메라 이미지에 [FramePadding] 여백(지금은 아래만)을 붙이고 채운다. 여백이 있는 방향만 채우므로 위·옆 연장 코드는 여백을 다시 두면 쓰인다. 프레임 사이 떨림을 줄이려 팔다리 축을 기억하므로
 * 카메라 하나에 하나를 만들어 프레임 순서대로 쓴다.
 *
 * 1. 실제 화면: 이미지 가장자리의 어두운 띠(에뮬레이터 카메라 등)는 빼고 실제 화면([contentBox])만 원본으로 본다.
 * 2. 배경: 실제 화면의 가장자리 줄(위·아래 줄, 왼쪽·오른쪽 열)을 바깥으로 늘린다. 그 줄에서 사람인 곳은
 *    양옆 배경색으로 메워 팔다리 색이 줄무늬로 남지 않게 한다.
 * 3. 팔다리: 팔꿈치·무릎이 화면 안에 있고, 그 아래 팔다리가 마스크에서 화면 끝까지 이어지면 잘린 것으로 본다.
 *    - 축: 관절에서 손목·발목(없으면 위팔·허벅지 방향) 쪽으로 가며 축에 수직인 단면을 재고, 단면 가운데들로 축을 한 번 바로잡는다.
 *    - 두께: 관절 근처를 뺀 단면 폭의 중앙값 하나로 고정한다. 원뿔처럼 벌어지거나 좁아지지 않고, 튀는 단면은 무시된다.
 *    - 떨림: 축 방향과 두께를 직전 프레임 값과 [SMOOTH]만큼 섞는다. [MAX_TURN]보다 많이 꺾이면 새 값으로 바로 바꾼다.
 *    - 길이: 관절에서 위팔·허벅지 길이 × [MAX_LENGTH_RATIO]까지만 그린다. 그 너머는 배경이다.
 *    - 색: 화면 끝 바로 안쪽 단면의 색을 두께 방향으로 그대로 늘린다.
 */
internal class LimbExtender {
    private class Axis(val angle: Float, val width: Float)
    private class Sample(val s: Int, val center: Float, val width: Float)
    private class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        fun contains(x: Int, y: Int) = x in left until right && y in top until bottom
    }

    private val previous = HashMap<Limb, Axis>()

    fun extend(pixels: IntArray, width: Int, height: Int, guide: LimbGuide?): PaddedFrame {
        val pad = FramePadding.of(width, height)
        val pw = width + pad.left + pad.right
        val ph = height + pad.top + pad.bottom
        val out = IntArray(pw * ph)
        for (y in 0 until height) System.arraycopy(pixels, y * width, out, (y + pad.top) * pw + pad.left, width)
        val c = contentBox(pixels, width, height).let { Box(it.left + pad.left, it.top + pad.top, it.right + pad.left, it.bottom + pad.top) }
        val usable = guide?.takeIf { it.width == pw && it.height == ph }
        Painter(out, pw, ph, c, usable?.mask).run {
            fillBackground()
            Limb.entries.forEach { limb -> if (usable == null || !drawLimb(limb, usable)) previous.remove(limb) }
        }
        return PaddedFrame(out, pw, ph, pad)
    }

    private inner class Painter(val out: IntArray, val w: Int, val h: Int, val c: Box, val mask: FloatArray?) {
        fun person(x: Int, y: Int) = mask != null && x in 0 until w && y in 0 until h && mask[y * w + x] >= PERSON

        fun fillBackground() {
            val top = clean(IntArray(c.right - c.left) { c.left + it }.map { it to c.top })
            val bottom = clean(IntArray(c.right - c.left) { c.left + it }.map { it to c.bottom - 1 })
            val left = clean(IntArray(c.bottom - c.top) { c.top + it }.map { c.left to it })
            val right = clean(IntArray(c.bottom - c.top) { c.top + it }.map { c.right - 1 to it })
            for (y in 0 until h) for (x in 0 until w) {
                if (c.contains(x, y)) continue
                val cx = x.coerceIn(c.left, c.right - 1) - c.left
                val cy = y.coerceIn(c.top, c.bottom - 1) - c.top
                out[y * w + x] = when {
                    y < c.top -> top[cx]
                    y >= c.bottom -> bottom[cx]
                    x < c.left -> left[cy]
                    else -> right[cy]
                }
            }
        }

        /** 가장자리 줄 [points]의 색. 사람인 곳은 양옆에 가장 가까운 배경색 사이 값으로 바꾼다. */
        private fun clean(points: List<Pair<Int, Int>>): IntArray {
            val source = IntArray(points.size) { out[points[it].second * w + points[it].first] }
            // 마스크는 직전 프레임 것이고 경계가 흐려 사람 가장자리가 남으므로 [PERSON_MARGIN]만큼 넓게 본다
            val marked = BooleanArray(points.size) { person(points[it].first, points[it].second) }
            val isPerson = BooleanArray(points.size) { i ->
                (max(0, i - PERSON_MARGIN)..min(points.size - 1, i + PERSON_MARGIN)).any { marked[it] }
            }
            return IntArray(points.size) { i ->
                if (!isPerson[i]) return@IntArray source[i]
                val l = (i downTo 0).firstOrNull { !isPerson[it] }
                val r = (i until points.size).firstOrNull { !isPerson[it] }
                when {
                    l != null && r != null -> blend(source[l], source[r], (i - l).toFloat() / (r - l))
                    else -> source[l ?: r ?: i]
                }
            }
        }

        fun drawLimb(limb: Limb, guide: LimbGuide): Boolean {
            val (jx, jy) = guide.joints[limb.joint] ?: return false
            val (rx, ry) = guide.joints[limb.root] ?: return false
            if (!c.contains(jx.toInt(), jy.toInt())) return false
            val maxLength = hypot(jx - rx, jy - ry) * MAX_LENGTH_RATIO
            var (dx, dy) = guide.joints[limb.tip]?.let { (tx, ty) -> unit(tx - jx, ty - jy) } ?: unit(jx - rx, jy - ry) ?: return false
            var ox = jx
            var oy = jy

            // 1차로 잰 단면 가운데들에 직선을 맞춰 축의 위치와 기울기를 바로잡고 다시 잰다
            val first = measure(ox, oy, dx, dy, maxLength) ?: return false
            val (a, b) = fitLine(first.map { it.s.toFloat() to it.center })
            ox += -dy * a
            oy += dx * a
            unit(dx - dy * b, dy + dx * b)?.let { (ux, uy) -> dx = ux; dy = uy }
            val samples = measure(ox, oy, dx, dy, maxLength) ?: return false

            val edge = samples.last().s + 1
            val stable = samples.filter { it.s >= edge * STABLE_FROM } // 팔꿈치·무릎 근처는 부풀어 있어 뺀다
            if (stable.size < MIN_SAMPLES) return false
            val center = median(stable.map { it.center })
            ox += -dy * center
            oy += dx * center
            var angle = atan2(dy, dx)
            var width = median(stable.map { it.width })
            previous[limb]?.let { prev ->
                val turn = wrap(angle - prev.angle)
                if (abs(turn) < MAX_TURN) {
                    angle = prev.angle + turn * SMOOTH
                    width = prev.width + (width - prev.width) * SMOOTH
                }
            }
            previous[limb] = Axis(angle, width)
            paint(ox, oy, cos(angle), sin(angle), width, edge, maxLength)
            return true
        }

        /** 축을 따라 1픽셀마다 단면을 잰다. 화면 끝까지 팔다리가 이어지면 단면 목록, 중간에 끊기면(잘린 게 아니면) null. */
        private fun measure(ox: Float, oy: Float, dx: Float, dy: Float, maxLength: Float): List<Sample>? {
            val samples = ArrayList<Sample>()
            var s = 0
            while (s <= maxLength) {
                val cx = ox + dx * s
                val cy = oy + dy * s
                if (!c.contains(cx.roundToInt(), cy.roundToInt())) return samples.takeIf { it.size >= MIN_SAMPLES }
                val (lo, hi) = crossSection(cx, cy, -dy, dx) ?: return null
                samples += Sample(s, (lo + hi) / 2f, (hi - lo + 1).toFloat())
                s++
            }
            return null // 상한 길이 안에서 화면 끝에 닿지 않았다
        }

        /** (cx, cy)를 지나 (nx, ny) 방향으로 본 사람 구간의 양 끝 오프셋. 가운데 근처에 사람이 없으면 null. */
        private fun crossSection(cx: Float, cy: Float, nx: Float, ny: Float): Pair<Int, Int>? {
            fun at(t: Int): Boolean {
                val x = (cx + nx * t).roundToInt()
                val y = (cy + ny * t).roundToInt()
                return c.contains(x, y) && person(x, y)
            }
            val seed = (0..SEARCH).asSequence().flatMap { sequenceOf(it, -it) }.firstOrNull(::at) ?: return null
            val limit = min(c.right - c.left, c.bottom - c.top) / 4 // 몸통까지 한 덩어리로 잡지 않게 막는다
            var lo = seed
            var hi = seed
            while (lo - seed > -limit && at(lo - 1)) lo--
            while (hi - seed < limit && at(hi + 1)) hi++
            return lo to hi
        }

        /** 화면 밖([c] 바깥) 중 축 위 0..[maxLength], 두께 [width] 안을 화면 끝 바로 안쪽 단면 색으로 칠한다. */
        private fun paint(ox: Float, oy: Float, dx: Float, dy: Float, width: Float, edge: Int, maxLength: Float) {
            val half = width / 2
            // 색은 칠할 화소와 같은 두께 위치 t의 원본 단면에서 바로 가져온다(미리 정수 칸으로 나눠 두면 반 칸씩 어긋난다)
            val sourceX = ox + dx * max(0, edge - SOURCE_BACK)
            val sourceY = oy + dy * max(0, edge - SOURCE_BACK)
            fun source(t: Float): Int {
                val x = (sourceX - dy * t).roundToInt().coerceIn(c.left, c.right - 1)
                val y = (sourceY + dx * t).roundToInt().coerceIn(c.top, c.bottom - 1)
                return out[y * w + x]
            }
            val xs = listOf(0f, maxLength).flatMap { s -> listOf(-half, half).map { t -> ox + dx * s - dy * t } }
            val ys = listOf(0f, maxLength).flatMap { s -> listOf(-half, half).map { t -> oy + dy * s + dx * t } }
            for (y in max(0, ys.min().toInt()) until min(h, ys.max().toInt() + 2)) {
                for (x in max(0, xs.min().toInt()) until min(w, xs.max().toInt() + 2)) {
                    if (c.contains(x, y)) continue
                    val s = (x - ox) * dx + (y - oy) * dy
                    val t = -(x - ox) * dy + (y - oy) * dx
                    if (s < 0 || s > maxLength || abs(t) > half) continue
                    out[y * w + x] = source(t)
                }
            }
        }
    }

    internal companion object {
        /** 이 값보다 어두운(R·G·B 모두) 화소가 [DARK_LINE_RATIO] 이상인 가장자리 줄은 원래 이미지의 빈 띠로 본다. */
        private const val DARK = 48 // 영상 압축 잡음이 낀 검은 띠도 잡는다
        private const val DARK_LINE_RATIO = 0.9f

        /** 빈 띠로 볼 수 있는 최대 두께 비율. 어두운 방에서 실제 화면을 지우지 않게 막는다. */
        private const val MAX_DARK_RATIO = 0.3f
        private const val PERSON = 0.5f

        /** 가장자리 줄에서 사람으로 볼 때 마스크보다 넓히는 폭(픽셀). */
        private const val PERSON_MARGIN = 4

        /** 단면을 이만큼 이상 재야 축과 두께를 믿는다. */
        private const val MIN_SAMPLES = 6

        /** 단면 가운데에서 사람을 찾는 거리(픽셀). */
        private const val SEARCH = 6

        /** 두께는 관절~화면 끝 구간 중 이 비율 뒤쪽 단면으로만 잰다. */
        private const val STABLE_FROM = 0.4f

        /** 색을 가져올 단면: 화면 끝에서 이만큼 안쪽. 경계 바로 위는 압축 잡음이 많다. */
        private const val SOURCE_BACK = 2

        /** 늘린 아래팔·정강이 길이 상한(위팔·허벅지 길이 대비). */
        internal const val MAX_LENGTH_RATIO = 1.0f

        /** 직전 프레임 축과 섞는 비율(1이면 이번 값만). */
        private const val SMOOTH = 0.5f
        private const val MAX_TURN = (Math.PI / 6).toFloat()

        /** 이미지 가장자리의 어두운 띠를 뺀 실제 화면. */
        internal fun contentBox(pixels: IntArray, width: Int, height: Int): Padding {
            fun dark(c: Int) = (c shr 16 and 0xFF) < DARK && (c shr 8 and 0xFF) < DARK && (c and 0xFF) < DARK
            fun darkRow(y: Int) = (0 until width).count { dark(pixels[y * width + it]) } >= width * DARK_LINE_RATIO
            fun darkCol(x: Int) = (0 until height).count { dark(pixels[it * width + x]) } >= height * DARK_LINE_RATIO
            val maxRows = (height * MAX_DARK_RATIO).toInt()
            val maxCols = (width * MAX_DARK_RATIO).toInt()
            var top = 0
            while (top < maxRows && darkRow(top)) top++
            var bottom = height
            while (height - bottom < maxRows && bottom - 1 > top && darkRow(bottom - 1)) bottom--
            var left = 0
            while (left < maxCols && darkCol(left)) left++
            var right = width
            while (width - right < maxCols && right - 1 > left && darkCol(right - 1)) right--
            return Padding(left, top, right, bottom) // 여기서는 오른쪽·아래가 끝 좌표(포함 안 함)다
        }

        /** (s, v) 점들에 v = a + b·s 직선을 최소제곱으로 맞춘 (a, b). */
        internal fun fitLine(points: List<Pair<Float, Float>>): Pair<Float, Float> {
            val n = points.size.toDouble()
            val ss = points.sumOf { it.first.toDouble() }
            val sv = points.sumOf { it.second.toDouble() }
            val sss = points.sumOf { it.first.toDouble() * it.first }
            val ssv = points.sumOf { it.first.toDouble() * it.second }
            val d = n * sss - ss * ss
            val b = if (d == 0.0) 0.0 else (n * ssv - ss * sv) / d
            return ((sv - b * ss) / n).toFloat() to b.toFloat()
        }

        private fun median(values: List<Float>) = values.sorted()[values.size / 2]

        private fun unit(x: Float, y: Float): Pair<Float, Float>? {
            val len = hypot(x, y)
            return if (len < 1e-3f) null else (x / len) to (y / len)
        }

        private fun wrap(angle: Float): Float {
            var a = angle
            while (a > Math.PI) a -= (2 * Math.PI).toFloat()
            while (a < -Math.PI) a += (2 * Math.PI).toFloat()
            return a
        }

        private fun blend(a: Int, b: Int, t: Float): Int {
            fun ch(shift: Int) = ((a shr shift and 0xFF) * (1 - t) + (b shr shift and 0xFF) * t).roundToInt() shl shift
            return (0xFF shl 24) or ch(16) or ch(8) or ch(0)
        }
    }
}

/** [LimbExtender.extend]로 여백을 붙인 새 비트맵과 그 여백. */
internal fun LimbExtender.extend(bitmap: Bitmap, guide: LimbGuide?): Pair<Bitmap, Padding> {
    val pixels = IntArray(bitmap.width * bitmap.height).also { bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height) }
    val frame = extend(pixels, bitmap.width, bitmap.height, guide)
    return Bitmap.createBitmap(frame.pixels, frame.width, frame.height, Bitmap.Config.ARGB_8888) to frame.padding
}
