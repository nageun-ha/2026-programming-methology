package com.example.prm_project.clip

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 녹화 파일이 바뀌거나 초기화된 뒤 들어오는 상태 변경을 검증한다. */
class ClipSessionStateTest {
    /** 이전 녹화의 완료가 새 녹화를 덮어쓰지 않는다. */
    @Test
    fun ignoresOldCompletionAfterNewRecording() {
        val state = ClipSessionState()
        val old = File("first.mp4")
        val current = File("second.mp4")
        state.begin(old)
        state.begin(current)

        assertTrue(state.update(current, ClipStatus.Finishing))
        assertFalse(state.update(old, ClipStatus.Ready(old)))
        assertEquals(ClipStatus.Finishing, state.status.value)
        assertTrue(state.update(current, ClipStatus.Ready(current)))
        assertEquals(ClipStatus.Ready(current), state.status.value)
    }

    /** 카메라 없는 운동을 시작한 뒤 이전 클립이 다시 나타나지 않는다. */
    @Test
    fun ignoresOldCompletionAfterReset() {
        val state = ClipSessionState()
        val old = File("first.mp4")
        state.begin(old)
        state.reset()

        assertFalse(state.update(old, ClipStatus.Ready(old)))
        assertEquals(ClipStatus.None, state.status.value)
    }
}
