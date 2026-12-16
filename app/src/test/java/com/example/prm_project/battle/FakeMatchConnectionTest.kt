package com.example.prm_project.battle

import com.example.prm_project.judge.DEMO_CHART
import com.example.prm_project.judge.FakeExerciseSession
import com.example.prm_project.model.ExerciseRecord
import com.example.prm_project.model.Grade
import java.time.LocalDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FakeMatchConnectionTest {
    private class Match(scope: TestScope, connection: FakeMatchConnection) {
        val session = FakeExerciseSession(
            scope.backgroundScope,
            clock = { scope.testScheduler.currentTime },
            today = { LocalDate.of(2026, 12, 15) },
            chart = DEMO_CHART,
        )
        val stops = mutableListOf<BattleCommand.StopExercise>()
        var record: ExerciseRecord? = null
        val driver = BattleDriver(scope.backgroundScope, connection, { scope.testScheduler.currentTime }) { command ->
            when (command) {
                BattleCommand.StartExercise -> session.start()
                is BattleCommand.StopExercise -> {
                    stops += command
                    record = session.stop()
                }
                else -> Unit
            }
        }

        init {
            scope.backgroundScope.launch { session.state.collect(driver::onExerciseState) }
        }
    }

    @Test
    fun `AI 대결은 인터넷 없이 처음부터 끝까지 진행되고 점수로 승패가 정해진다`() = runTest {
        val connection = FakeMatchConnection(backgroundScope, aiGrade = { Grade.GREAT })
        val match = Match(this, connection)
        runCurrent()
        match.driver.onCountdownDone()
        advanceTimeBy(60_000L)
        runCurrent()

        val state = match.driver.state.value
        assertEquals(BattlePhase.DECIDED, state.phase)
        // 30번 모두 GREAT: 60점 + 콤보 보너스 26점
        assertEquals(86, state.opponentScore)
        // 가짜 세션은 PERFECT·GREAT·BAD·MISS를 돌려 콤보 보너스가 없다: 7바퀴 × 6점 + PERFECT·GREAT 5점
        assertEquals(47, state.myScore)
        assertEquals(MatchOutcome.LOSE, state.outcome)
        assertTrue(match.stops.isEmpty())
        val room = connection.room.value!!
        assertEquals(RoomStatus.FINISHED, room.status)
        assertTrue(room.players.values.all { it.finished })
    }

    @Test
    fun `AI가 멈추면 5초 뒤 AI 기권패가 되고 내 기록은 저장 대상이다`() = runTest {
        val connection = FakeMatchConnection(backgroundScope, aiGrade = { Grade.PERFECT }, aiStallAtBeat = 10)
        val match = Match(this, connection)
        runCurrent()
        match.driver.onCountdownDone()
        advanceTimeBy(20_000L)
        runCurrent()

        val state = match.driver.state.value
        assertEquals(BattlePhase.DECIDED, state.phase)
        assertEquals(MatchOutcome.WIN, state.outcome)
        assertEquals(listOf(BattleCommand.StopExercise(saveRecord = true)), match.stops)
        assertNotNull(match.record)
    }

    @Test
    fun `AI가 기권하면 내 운동도 바로 끝나고 내가 이긴다`() = runTest {
        val connection = FakeMatchConnection(backgroundScope, aiLeaveAtBeat = 8)
        val match = Match(this, connection)
        runCurrent()
        match.driver.onCountdownDone()
        advanceTimeBy(8_500L)
        runCurrent()

        assertEquals(MatchOutcome.WIN, match.driver.state.value.outcome)
        assertEquals(listOf(BattleCommand.StopExercise(saveRecord = true)), match.stops)
    }

    @Test
    fun `내가 기권하면 기록을 저장하지 않고 방은 finished가 된다`() = runTest {
        val connection = FakeMatchConnection(backgroundScope)
        val match = Match(this, connection)
        runCurrent()
        match.driver.onCountdownDone()
        advanceTimeBy(5_000L)
        match.driver.leave()
        runCurrent()

        assertEquals(BattlePhase.LEFT, match.driver.state.value.phase)
        assertEquals(listOf(BattleCommand.StopExercise(saveRecord = false)), match.stops)
        val room = connection.room.value!!
        assertEquals(RoomStatus.FINISHED, room.status)
        assertEquals(false, room.players.getValue(FakeMatchConnection.ME).connected)
    }

    @Test
    fun `AI 자세 창은 휴식 박자에 서 있고 자세 박자에는 목표 자세를 보여 준다`() = runTest {
        val connection = FakeMatchConnection(backgroundScope)
        val match = Match(this, connection)
        val standing = (connection.opponentPose.value as OpponentPose.Shown).pose
        runCurrent()
        match.driver.onCountdownDone()
        runCurrent()
        // 데모 채보는 휴식 3박 뒤 스쿼트 4박이다. 박자 1(휴식)과 박자 4(스쿼트)를 본다.
        advanceTimeBy(1_500L)
        val rest = connection.opponentPose.value as OpponentPose.Shown
        assertEquals(standing, rest.pose)
        assertEquals(2, rest.sequence)
        advanceTimeBy(3_000L)
        val squat = connection.opponentPose.value as OpponentPose.Shown
        assertEquals(5, squat.sequence)
        assertTrue(squat.pose != standing)
        assertTrue(squat.pose.points.isNotEmpty())
    }
}
