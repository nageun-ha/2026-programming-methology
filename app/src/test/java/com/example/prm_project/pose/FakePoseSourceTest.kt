package com.example.prm_project.pose

import com.example.prm_project.model.DetectionState
import com.example.prm_project.model.Joint
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FakePoseSourceTest {

    /** 기기가 켜진 지 100초 된 시점에 수집을 시작한다고 가정한다. 시계는 가상 시간을 따라간다. */
    private fun TestScope.source() = FakePoseSource(clock = { START + testScheduler.currentTime })

    @Test
    fun `첫 3초 동안 프레임 90개`() = runTest {
        val frames = source().frames.takeWhile { it.timestampMs < START + 3000 }.toList()

        assertEquals(90, frames.size)
        assertEquals(START, frames.first().timestampMs) // elapsedRealtime 기준
        assertEquals(3000L, testScheduler.currentTime)
    }

    @Test
    fun `2~4초 사이 오른손목이 오른어깨보다 위`() = runTest {
        val raised = source().frames
            .takeWhile { it.timestampMs < START + 4000 }.toList()
            .filter { it.timestampMs >= START + 2000 }

        assertTrue(raised.isNotEmpty())
        raised.forEach {
            val wrist = it.landmarks.getValue(Joint.RIGHT_WRIST)
            val shoulder = it.landmarks.getValue(Joint.RIGHT_SHOULDER)
            assertTrue("t=${it.timestampMs}", wrist.y < shoulder.y)
        }
    }

    @Test
    fun `수집 쪽이 느려도 프레임 시각이 실제 시계보다 늦어지지 않는다`() = runTest {
        var lag = 0L
        source().frames
            .onEach { delay(5) } // 수집 쪽 처리 시간
            .take(300)
            .collect { lag = START + testScheduler.currentTime - it.timestampMs }

        assertTrue("lag=${lag}ms", lag < 50)
    }

    @Test
    fun `수집 쪽이 한 프레임보다 느리면 밀린 프레임을 건너뛰어 늦어짐이 한 프레임 미만이다`() = runTest {
        var lag = 0L
        source().frames
            .take(100)
            .collect {
                lag = START + testScheduler.currentTime - it.timestampMs // 받는 순간의 늦어짐
                delay(50) // 30fps 한 프레임(33ms)보다 긴 처리
            }

        assertTrue("lag=${lag}ms", lag < 34)
    }

    @Test
    fun `수집 쪽이 계산만 하느라 밀려도 다른 코루틴에 차례를 넘긴다`() = runTest {
        var now = START
        var otherRan = false
        launch { otherRan = true } // 같은 스레드에서 차례를 기다리는 다른 작업(화면 갱신·터치 입력 등)
        FakePoseSource(clock = { now }).frames
            .take(5)
            .collect { now += 50 } // suspend 없이 한 프레임(33ms)보다 오래 걸리는 계산

        assertTrue(otherRan)
    }

    @Test
    fun `손실 구간 감지 상태와 반복`() {
        val source = FakePoseSource()

        val software = source.frameAt(4100) // 직전 자세(오른손 들기)를 유지
        assertEquals(DetectionState.SOFTWARE_LOSS, software.detection)
        assertTrue(software.landmarks.getValue(Joint.RIGHT_WRIST).y < software.landmarks.getValue(Joint.RIGHT_SHOULDER).y)

        val out = source.frameAt(4500)
        assertEquals(DetectionState.USER_CAUSED_LOSS, out.detection)
        assertTrue(out.landmarks.isEmpty())
        assertEquals(Joint.entries.toSet(), out.outOfFrame)
        assertEquals(1f, out.edge.right)

        assertEquals(DetectionState.DETECTED, source.frameAt(5300).detection)
    }

    private companion object {
        const val START = 100_000L
    }
}
