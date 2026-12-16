package com.example.prm_project.pose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LimbExtensionTest {

    private val w = 40
    private val h = 40
    private val pad = FramePadding.of(w, h) // 아래 14
    private val pw = w + pad.left + pad.right
    private val ph = h + pad.top + pad.bottom
    private val sky = 0xFF0000FF.toInt()
    private val floor = 0xFF00FF00.toInt()
    private val limb = 0xFFFF0000.toInt()
    private val black = 0xFF000000.toInt()

    private fun base() = IntArray(w * h) { if (it / w < h / 2) sky else floor }
    private fun rect(xs: IntRange, ys: IntRange) = xs.flatMap { x -> ys.map { x to it } }

    /** 원래 좌표 [points]에 팔다리를 칠한 그림과, 여백 좌표 기준 마스크 */
    private fun scene(points: Collection<Pair<Int, Int>>, pixels: IntArray = base()): Pair<IntArray, FloatArray> {
        val mask = FloatArray(pw * ph)
        points.forEach { (x, y) ->
            pixels[y * w + x] = limb
            mask[(y + pad.top) * pw + x + pad.left] = 1f
        }
        return pixels to mask
    }

    /** 원래 좌표로 준 관절을 여백 좌표로 옮긴 단서 */
    private fun guide(mask: FloatArray, vararg joints: Pair<Int, Pair<Float, Float>>) =
        LimbGuide(pw, ph, mask, joints.associate { (i, p) -> i to (p.first + pad.left to p.second + pad.top) })

    private fun extend(points: Collection<Pair<Int, Int>>, vararg joints: Pair<Int, Pair<Float, Float>>, pixels: IntArray = base(), extender: LimbExtender = LimbExtender()): PaddedFrame {
        val (image, mask) = scene(points, pixels)
        return extender.extend(image, w, h, guide(mask, *joints))
    }

    /** 원래 좌표 (x, y)의 색. 여백이면 음수나 [w]·[h] 이상도 된다. */
    private fun PaddedFrame.at(x: Int, y: Int) = pixels[(y + pad.top) * width + x + pad.left]
    private fun PaddedFrame.limbInRow(y: Int) = (-pad.left until w + pad.right).count { at(it, y) == limb }

    private val leg = arrayOf(23 to (19.5f to -10f), 25 to (19.5f to 20f)) // 허벅지 30 → 무릎 아래 y=50까지

    @Test
    fun `단서가 없으면 맨 아랫줄을 아래로 늘린다`() {
        val pixels = base().also { it[0] = black; it[w * h - 1] = limb }
        val frame = LimbExtender().extend(pixels, w, h, guide = null)

        assertEquals(pw, frame.width)
        assertEquals(ph, frame.height)
        assertEquals(floor, frame.at(5, 45)) // 아래: 맨 아랫줄
        assertEquals(limb, frame.at(39, 45)) // 오른쪽 끝 열: 그 열의 맨 아래 화소
    }

    @Test
    fun `원뿔처럼 좁아지는 다리도 두께 하나로 늘리고 허벅지 길이에서 멈춘다`() {
        val frame = extend(rect(17..22, 20..27) + rect(18..21, 28..39), *leg)

        val widths = (40..50).map { frame.limbInRow(it) }
        assertTrue("두께가 일정해야 한다: $widths", widths.toSet().size == 1)
        assertTrue("두께 $widths", widths[0] in 4..5)
        assertEquals(0, frame.limbInRow(52)) // 상한 너머는 배경
        assertEquals(floor, frame.at(19, 52))
    }

    @Test
    fun `튀는 단면 하나는 두께에 영향을 주지 않는다`() {
        val straight = extend(rect(18..21, 20..39), *leg)
        val spiky = extend(rect(18..21, 20..39) + rect(10..29, 33..33), *leg)

        assertEquals(straight.limbInRow(45), spiky.limbInRow(45))
    }

    @Test
    fun `화면 안에서 끝나는 팔다리는 늘리지 않는다`() {
        val frame = extend(rect(18..21, 20..30), *leg)

        assertEquals(floor, frame.at(19, 45))
    }

    @Test
    fun `아래 검은 띠는 건너뛰고 실제 화면 끝부터 늘린다`() {
        val pixels = base().also { p -> for (y in 36 until h) for (x in 0 until w) p[y * w + x] = black }
        assertEquals(36, LimbExtender.contentBox(pixels, w, h).bottom)

        val frame = extend(rect(18..21, 20..35), *leg, pixels = pixels)
        assertEquals(limb, frame.at(19, 37)) // 검은 띠 자리부터 다리
        assertEquals(floor, frame.at(5, 37)) // 띠의 배경은 바닥색
        assertEquals(limb, frame.at(19, 45))
    }

    @Test
    fun `두께는 직전 프레임과 섞어 갑자기 바뀌지 않는다`() {
        val thin = extend(rect(18..21, 20..39), *leg).limbInRow(45)
        val thick = extend(rect(16..23, 20..39), *leg).limbInRow(45)

        val extender = LimbExtender()
        extend(rect(18..21, 20..39), *leg, extender = extender)
        val mixed = extend(rect(16..23, 20..39), *leg, extender = extender).limbInRow(45)
        assertTrue("$thin < $mixed < $thick", mixed in (thin + 1) until thick)
    }
}
