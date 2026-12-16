package com.example.prm_project.pose

import com.example.prm_project.model.Joint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FramePaddingTest {

    @Test
    fun `늘린 크기에서 원래 크기로 정확히 되돌린다`() {
        (1..4000).forEach { n ->
            assertEquals(n, FramePadding.originalWidth(FramePadding.paddedWidth(n)))
            assertEquals(n, FramePadding.originalHeight(FramePadding.paddedHeight(n)))
        }
    }

    @Test
    fun `480x640은 아래에만 224를 붙인다`() {
        assertEquals(Padding(0, 0, 0, 224), FramePadding.of(480, 640))
        assertEquals(480, FramePadding.paddedWidth(480))
        assertEquals(864, FramePadding.paddedHeight(640))
    }

    @Test
    fun `여백을 빼면 원래 좌표, 여백에 찍힌 관절은 화면 밖이 된다`() {
        val pad = FramePadding.of(480, 640)
        val mapper = FrameMapper(480, 640, rotationDegrees = 0, mirror = false)
        // CameraPoseSource처럼 여백 붙인 이미지 픽셀 좌표에서 여백을 빼서 넣는다
        fun at(index: Int, x: Float, y: Float) = RawLandmark(index, x - pad.left, y - pad.top, 0.9f)
        val mapped = mapper.map(listOf(at(25, 240f, 600f), at(15, 240f, -50f), at(27, 240f, 800f)))

        assertEquals(600f / 640, mapped.getValue(Joint.LEFT_KNEE).y, 1e-4f)
        assertEquals(0.5f, mapped.getValue(Joint.LEFT_KNEE).x, 1e-4f)
        assertTrue(mapped.getValue(Joint.LEFT_WRIST).y < 0f) // 화면 위 밖
        assertTrue(mapped.getValue(Joint.LEFT_ANKLE).y > 1f) // 아래 여백
    }
}
