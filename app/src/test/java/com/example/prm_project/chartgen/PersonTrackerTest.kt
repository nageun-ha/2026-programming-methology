package com.example.prm_project.chartgen

import com.example.prm_project.model.DetectionState
import com.example.prm_project.model.Joint
import com.example.prm_project.model.Landmark
import com.example.prm_project.model.PoseFrame
import org.junit.Assert.assertEquals
import org.junit.Test

class PersonTrackerTest {
    @Test
    fun `처음 1초에 몸통이 가장 큰 사람을 고르고 비슷하면 많이 움직인 사람을 고른다`() {
        val big = List(5) { listOf(Torso(100f, 200f, 120f), Torso(300f, 200f, 100f)) }
        assertEquals(Torso(100f, 200f, 120f), seedTarget(big))
        val moving = List(5) { t -> listOf(Torso(100f, 200f, 100f), Torso(300f + 10 * t, 200f, 98f)) }
        assertEquals(300f, seedTarget(moving)!!.x)
    }

    @Test
    fun `사람 순서가 바뀌어도 원래 사람을 따라가고 멀리 있는 사람만 남으면 버린다`() {
        // 몸통 길이 0.25(= 100px)인 A가 조금씩 움직이고, B는 200px 떨어져 서 있다. 6번째부터 목록 순서가 바뀐다.
        fun person(x: Float, t: Long) = PoseFrame(
            mapOf(
                Joint.LEFT_SHOULDER to Landmark(x, 0.25f, 1f), Joint.RIGHT_SHOULDER to Landmark(x, 0.25f, 1f),
                Joint.LEFT_HIP to Landmark(x, 0.5f, 1f), Joint.RIGHT_HIP to Landmark(x, 0.5f, 1f),
            ),
            imageWidth = 400, imageHeight = 400, timestampMs = t, detection = DetectionState.DETECTED,
        )
        val a = { i: Int -> person(0.25f + i * 0.0025f, i * 100L) }
        val b = { i: Int -> person(0.75f, i * 100L) }
        val frames = (0 until 5).map { listOf(a(it), b(it)) } + (5 until 10).map { listOf(b(it), a(it)) } +
            listOf(listOf(b(10)), emptyList(), listOf(b(12), a(12)))

        val picked = trackOnePerson(frames)

        assertEquals((0 until 10).map { it * 100L } + 1200L, picked.map { it.timestampMs })
        picked.forEach { assertEquals(true, it.landmarks.getValue(Joint.LEFT_HIP).x < 0.5f) }
    }

    @Test
    fun `가장 가까운 사람도 몸통 길이 절반보다 멀면 null이다`() {
        val prev = Torso(0f, 0f, 100f)
        assertEquals(0, choosePerson(listOf(Torso(50f, 0f, 100f)), prev))
        assertEquals(null, choosePerson(listOf(Torso(51f, 0f, 100f)), prev))
        assertEquals(null, choosePerson(emptyList(), prev))
    }
}
