package com.example.prm_project.ui.exercise

import com.example.prm_project.judge.FramingHint
import org.junit.Assert.*
import org.junit.Test

class ReadyOverlayTest {
    @Test
    fun `모든 FramingHint에 비어 있지 않은 안내 문구가 있다`() {
        FramingHint.entries.forEach { assertTrue(framingMessage(it).isNotBlank()) }
    }

    @Test
    fun `OK가 아니면 카운트다운이 멈추고 다시 OK가 되면 이어서 진행된다`() {
        var rem = advanceReadyMs(DEFAULT_READY_MS, 1_000L, FramingHint.OK)
        assertEquals(2_000L, rem)
        assertEquals(2, readyDisplaySeconds(rem))
        rem = advanceReadyMs(rem, 1_500L, FramingHint.STEP_BACK)
        assertEquals(2_000L, rem)
        rem = advanceReadyMs(rem, 1_200L, FramingHint.OK)
        assertEquals(800L, rem)
        assertEquals(1, readyDisplaySeconds(rem))
        rem = advanceReadyMs(rem, 1_000L, FramingHint.OK)
        assertEquals(0L, rem)
        assertEquals(0, readyDisplaySeconds(rem))
    }
}