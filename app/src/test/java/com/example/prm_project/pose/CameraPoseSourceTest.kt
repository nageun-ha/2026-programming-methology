package com.example.prm_project.pose

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraPoseSourceTest {
    @Test
    fun `결과 간격이 1초를 넘을 때만 카메라 재연결로 본다`() {
        assertFalse("첫 결과", isReconnect(previousMs = -1, timestampMs = 5_000))
        assertFalse("평소 간격", isReconnect(previousMs = 5_000, timestampMs = 5_033))
        assertFalse("경계", isReconnect(previousMs = 5_000, timestampMs = 6_000))
        assertTrue("1.5초 끊김", isReconnect(previousMs = 5_000, timestampMs = 6_500))
        assertTrue("몇 분 끊김", isReconnect(previousMs = 5_000, timestampMs = 185_000))
    }
}
