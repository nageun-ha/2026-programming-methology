package com.example.prm_project.battle

import org.junit.Assert.assertEquals
import org.junit.Test

class MatchOutcomeTest {
    private fun player(finished: Boolean, score: Int = 0, connected: Boolean = true) =
        PlayerSnapshot(ready = true, connected = connected, finished = finished, score = score)

    @Test
    fun `둘 다 완주하면 점수가 높은 쪽이 이긴다`() {
        assertEquals(MatchOutcome.WIN, decideOutcome(player(true, 80), player(true, 70)))
        assertEquals(MatchOutcome.LOSE, decideOutcome(player(true, 70), player(true, 80)))
    }

    @Test
    fun `둘 다 완주하고 점수가 같으면 무승부`() {
        assertEquals(MatchOutcome.DRAW, decideOutcome(player(true, 75), player(true, 75)))
    }

    @Test
    fun `완주 점수 비교는 연결 여부와 상관없다`() {
        assertEquals(MatchOutcome.WIN, decideOutcome(player(true, 80), player(true, 70, connected = false)))
    }

    @Test
    fun `한 명만 완주하면 점수와 상관없이 그 사람이 이긴다`() {
        assertEquals(MatchOutcome.WIN, decideOutcome(player(true, 10), player(false, 90)))
        assertEquals(MatchOutcome.LOSE, decideOutcome(player(false, 90), player(true, 10)))
    }

    @Test
    fun `둘 다 못 끝내면 연결이 끊긴 한 명이 진다`() {
        assertEquals(MatchOutcome.WIN, decideOutcome(player(false, 10), player(false, 90, connected = false)))
        assertEquals(MatchOutcome.LOSE, decideOutcome(player(false, 90, connected = false), player(false, 10)))
    }

    @Test
    fun `둘 다 못 끝내고 둘 다 연결돼 있거나 둘 다 끊겼으면 경기 무효`() {
        assertEquals(MatchOutcome.VOID, decideOutcome(player(false), player(false)))
        assertEquals(MatchOutcome.VOID, decideOutcome(player(false, connected = false), player(false, connected = false)))
    }
}
