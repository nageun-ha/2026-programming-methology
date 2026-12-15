package com.example.prm_project.ui.battle

import com.example.prm_project.battle.BattlePhase
import com.example.prm_project.battle.FakeMatchConnection
import com.example.prm_project.battle.MatchOutcome
import com.example.prm_project.judge.DEMO_CHART
import com.example.prm_project.judge.FakeExerciseSession
import com.example.prm_project.model.Grade
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BattleViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.newViewModel(connection: (CoroutineScope) -> FakeMatchConnection) =
        BattleViewModel(clock = { testScheduler.currentTime }, aiConnection = { scope, _ -> connection(scope) })

    /** 화면이 하는 일: 시작 요청을 보면 세션을 시작하고, 중단 요청을 보면 멈춘다. */
    private fun TestScope.play(vm: BattleViewModel, totalMs: Long): FakeExerciseSession {
        val session = FakeExerciseSession(
            backgroundScope,
            clock = { testScheduler.currentTime },
            today = { LocalDate.of(2026, 12, 15) },
            chart = DEMO_CHART,
            gradeCycle = listOf(Grade.PERFECT),
        )
        vm.attachExercise(session.state)
        vm.onCountdownDone()
        runCurrent()
        assertTrue(vm.exerciseStartRequested)
        session.start()
        var elapsed = 0L
        while (elapsed < totalMs) {
            advanceTimeBy(250L)
            runCurrent()
            elapsed += 250L
            if (vm.stopRequest != null) {
                session.stop()
                break
            }
        }
        return session
    }

    @Test
    fun `AI 대결은 카운트다운 뒤 시작해 끝까지 가고 기록을 저장 대상으로 둔다`() = runTest(dispatcher) {
        val vm = newViewModel { FakeMatchConnection(it, aiGrade = { Grade.GREAT }) }
        vm.startAiMatch()
        runCurrent()
        assertFalse(vm.exerciseStartRequested)

        play(vm, 60_000L)
        val state = vm.match!!.driver.state.value
        assertEquals(BattlePhase.DECIDED, state.phase)
        assertEquals(116, state.myScore)
        assertEquals(86, state.opponentScore)
        assertEquals(MatchOutcome.WIN, state.outcome)
        assertNull(vm.stopRequest)
        assertTrue(vm.saveRecord)
        vm.endMatch()
    }

    @Test
    fun `AI가 기권하면 운동을 멈추고 그때까지의 기록을 저장한다`() = runTest(dispatcher) {
        val vm = newViewModel { FakeMatchConnection(it, aiLeaveAtBeat = 8) }
        vm.startAiMatch()
        runCurrent()
        play(vm, 20_000L)
        assertEquals(true, vm.stopRequest)
        assertTrue(vm.saveRecord)
        assertEquals(MatchOutcome.WIN, vm.match!!.driver.state.value.outcome)
        vm.endMatch()
    }

    @Test
    fun `내가 기권하면 운동을 멈추고 기록을 저장하지 않는다`() = runTest(dispatcher) {
        val vm = newViewModel { FakeMatchConnection(it) }
        vm.startAiMatch()
        runCurrent()
        play(vm, 3_000L)
        vm.leave()
        runCurrent()
        assertEquals(false, vm.stopRequest)
        assertFalse(vm.saveRecord)
        assertEquals(BattlePhase.LEFT, vm.match!!.driver.state.value.phase)
        vm.endMatch()
        assertNull(vm.match)
    }

    @Test
    fun `새 대결을 시작하면 이전 대결의 요청과 기록 처리 표시를 지운다`() = runTest(dispatcher) {
        val vm = newViewModel { FakeMatchConnection(it) }
        val first = vm.startAiMatch()
        runCurrent()
        play(vm, 3_000L)
        vm.leave()
        vm.markRecordHandled()
        runCurrent()

        val second = vm.startAiMatch()
        assertTrue(first != second)
        assertFalse(vm.exerciseStartRequested)
        assertNull(vm.stopRequest)
        assertFalse(vm.recordHandled)
        assertEquals(BattlePhase.COUNTDOWN, vm.match!!.driver.state.value.phase)
        vm.endMatch()
    }

    @Test
    fun `복원돼 새로 만들어진 ViewModel에는 이어 할 대결이 없다`() {
        assertNull(BattleViewModel(clock = { 0L }).match)
    }
}
