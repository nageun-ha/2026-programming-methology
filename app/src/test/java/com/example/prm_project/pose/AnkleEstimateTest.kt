package com.example.prm_project.pose

import com.example.prm_project.model.Joint
import com.example.prm_project.model.Landmark
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AnkleEstimateTest {

    private fun lm(x: Float, y: Float) = Landmark(x, y, 0.9f)

    @Test
    fun `발목이 없으면 허벅지 방향으로 허벅지 길이만큼 이어 추정한다`() {
        val landmarks = mapOf(Joint.LEFT_HIP to lm(0.4f, 0.5f), Joint.LEFT_KNEE to lm(0.45f, 0.75f))

        val ankle = AnkleEstimate.missing(landmarks).getValue(Joint.LEFT_ANKLE)
        assertEquals(0.5f, ankle.x, 1e-5f)
        assertEquals(1.0f, ankle.y, 1e-5f)
        assertEquals(0f, ankle.likelihood)
    }

    @Test
    fun `잡힌 발목은 그대로 두고 추정하지 않는다`() {
        val landmarks = mapOf(
            Joint.LEFT_HIP to lm(0.4f, 0.5f), Joint.LEFT_KNEE to lm(0.4f, 0.7f), Joint.LEFT_ANKLE to lm(0.4f, 0.9f),
            Joint.RIGHT_HIP to lm(0.6f, 0.5f), Joint.RIGHT_KNEE to lm(0.6f, 0.7f),
        )

        assertEquals(setOf(Joint.RIGHT_ANKLE), AnkleEstimate.missing(landmarks).keys)
    }

    @Test
    fun `무릎이나 엉덩이가 없으면 추정하지 않는다`() {
        assertTrue(AnkleEstimate.missing(mapOf(Joint.LEFT_HIP to lm(0.4f, 0.5f))).isEmpty())
        assertTrue(AnkleEstimate.missing(mapOf(Joint.RIGHT_KNEE to lm(0.6f, 0.7f))).isEmpty())
    }

    @Test
    fun `무릎이 엉덩이보다 위면 추정하지 않는다`() {
        val landmarks = mapOf(Joint.LEFT_HIP to lm(0.4f, 0.5f), Joint.LEFT_KNEE to lm(0.45f, 0.3f))

        assertTrue(AnkleEstimate.missing(landmarks).isEmpty())
    }

    @Test
    fun `MediaPipe가 낸 발목이 있으면 신뢰도가 낮아도 그 점을 쓴다`() {
        val landmarks = mapOf(Joint.LEFT_HIP to lm(0.4f, 0.5f), Joint.LEFT_KNEE to lm(0.45f, 0.75f))
        val unsure = Landmark(0.3f, 0.9f, 0.2f) // 무릎을 굽혀 뒤로 간 발목

        assertEquals(unsure, AnkleEstimate.missing(landmarks, mapOf(Joint.LEFT_ANKLE to unsure)).getValue(Joint.LEFT_ANKLE))
    }
}
