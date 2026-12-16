package com.example.prm_project.routine

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutineTest {
    @Test
    fun `저장한 루틴 목록을 그대로 다시 읽는다`() {
        val routines = listOf(
            Routine("a", "아침 루틴", listOf("demo", "lower_body", "demo", "tempo"), shareCode = "ABC234"),
            Routine("b", "짧게", listOf("shuffle")),
        )
        assertEquals(routines, decodeRoutines(encodeRoutines(routines)))
        assertEquals(emptyList<Routine>(), decodeRoutines(null))
    }

    @Test
    fun `이름의 탭과 줄바꿈은 저장 형식을 깨지 않는다`() {
        val routine = Routine("a", "첫\t줄\n둘째", listOf("demo"))
        assertEquals("첫 줄 둘째", decodeRoutines(encodeRoutines(listOf(routine))).single().name)
        assertEquals(Routine.NAME_MAX, Routine.cleanName("가".repeat(50)).length)
    }

    @Test
    fun `모르는 채보는 버리고 채보가 없는 루틴은 읽지 않는다`() {
        assertEquals(listOf("demo", "tempo"), Routine.parseCharts("demo,없는채보,tempo"))
        assertEquals(Routine.MAX_STEPS, Routine.parseCharts(List(20) { "demo" }.joinToString(",")).size)
        assertEquals(emptyList<Routine>(), decodeRoutines("a\t이름\t없는채보\t\n깨진 줄"))
    }

    @Test
    fun `받은 루틴은 내 채보 자리인 code 항목도 남긴다`() {
        assertEquals(listOf("demo", "code:ABC234"), Routine.parseSharedCharts("demo,code:ABC234,code:abc,my_xxxxxx"))
        assertEquals(listOf("demo"), Routine.parseCharts("demo,code:ABC234"))
    }

    @Test
    fun `요약은 채보 이름을 순서대로 잇는다`() {
        assertEquals("기본 → 하체 집중 → 기본 → 빠른 템포", Routine("a", "r", listOf("demo", "lower_body", "demo", "tempo")).summary)
    }

    @Test
    fun `공유 코드는 헷갈리는 글자 없이 6자이고 입력을 정리해 확인한다`() {
        val random = Random(7)
        repeat(200) {
            val code = RoutineCodes.new(random)
            assertTrue(code, RoutineCodes.isValid(code))
            assertTrue(code, code.none { it in "01OIL" })
        }
        assertEquals("ABC234", RoutineCodes.normalize("abc-234 "))
        assertFalse(RoutineCodes.isValid("ABC10O"))
        assertFalse(RoutineCodes.isValid("ABC23"))
    }
}
