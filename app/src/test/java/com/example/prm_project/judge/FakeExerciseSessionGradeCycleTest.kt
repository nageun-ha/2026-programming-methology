package com.example.prm_project.judge

import com.example.prm_project.model.Grade
import java.time.LocalDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FakeExerciseSessionGradeCycleTest {
    @Test
    fun `등급 순서를 주면 자세 박자마다 그 순서대로 돌린다`() = runTest {
        val session = FakeExerciseSession(
            backgroundScope,
            clock = { 0L },
            today = { LocalDate.of(2026, 12, 15) },
            gradeCycle = listOf(Grade.MISS, Grade.PERFECT),
        )
        session.start()
        advanceTimeBy(20_000L)
        runCurrent()
        // 기본 채보의 자세 박자 9개: MISS, PERFECT, MISS, ... 순서
        val record = session.stop()
        assertEquals(mapOf(Grade.PERFECT to 4, Grade.GREAT to 0, Grade.BAD to 0, Grade.MISS to 5), record.gradeCounts)
    }

    @Test
    fun `등급 순서를 주지 않으면 기본 순서와 같다`() {
        assertEquals(listOf(Grade.PERFECT, Grade.GREAT, Grade.BAD, Grade.MISS), FakeExerciseSession.GRADE_CYCLE)
    }
}
