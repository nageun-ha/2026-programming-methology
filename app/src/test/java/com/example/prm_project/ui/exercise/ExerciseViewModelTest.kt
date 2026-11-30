package com.example.prm_project.ui.exercise

import com.example.prm_project.judge.ExerciseSession
import com.example.prm_project.judge.FakeExerciseSession
import com.example.prm_project.model.ExercisePhase
import com.example.prm_project.model.ExerciseRecord
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ExerciseViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    private class CountingSession(private val delegate: ExerciseSession) : ExerciseSession by delegate {
        var startCalls = 0
        var stopCalls = 0
        override fun start() {
            startCalls++
            delegate.start()
        }
        override fun stop(): ExerciseRecord {
            stopCalls++
            return delegate.stop()
        }
    }

    private fun newViewModel(): Pair<ExerciseViewModel, CountingSession> {
        lateinit var session: CountingSession
        val vm = ExerciseViewModel(FakeExerciseSession.DEFAULT_CHART) { scope, chart ->
            CountingSession(FakeExerciseSession(scope, clock = { 0L }, today = { LocalDate.of(2026, 11, 30) }, chart = chart))
                .also { session = it }
        }
        return vm to session
    }

    @Test
    fun `종료 버튼을 여러 번 눌러도 stop과 finished는 한 번만 전달된다`() = runTest(dispatcher) {
        val (vm, session) = newViewModel()
        val received = mutableListOf<ExerciseRecord>()
        val job = backgroundScope.launch { vm.finished.collect(received::add) }

        vm.start()
        advanceTimeBy(2_000L); runCurrent()
        vm.finish(); vm.finish(); runCurrent()

        assertEquals(1, session.stopCalls)
        assertEquals(1, received.size)
        job.cancel()
    }

    @Test
    fun `FINISHED 도달 뒤 종료 버튼을 눌러도 stop과 finished는 한 번만 전달된다`() = runTest(dispatcher) {
        val (vm, session) = newViewModel()
        val received = mutableListOf<ExerciseRecord>()
        val job = backgroundScope.launch { vm.finished.collect(received::add) }

        vm.start()
        advanceUntilIdle()
        assertEquals(ExercisePhase.FINISHED, vm.state.value.phase)
        vm.finish(); runCurrent()

        assertEquals(1, session.stopCalls)
        assertEquals(1, received.size)
        job.cancel()
    }

    @Test
    fun `시작 전에 finish가 먼저 불리면 이후 start를 호출해도 세션이 시작되지 않는다`() = runTest(dispatcher) {
        val (vm, session) = newViewModel()
        vm.finish()
        vm.start(); runCurrent()

        assertEquals(0, session.startCalls)
        assertEquals(1, session.stopCalls)
    }

    @Test
    fun `종료 뒤 회전처럼 start와 finished 수집을 다시 실행해도 재시작이나 중복 전달이 없다`() = runTest(dispatcher) {
        val (vm, session) = newViewModel()
        val first = mutableListOf<ExerciseRecord>()
        val second = mutableListOf<ExerciseRecord>()

        val job1 = backgroundScope.launch { vm.finished.collect(first::add) }
        vm.start(); vm.finish(); runCurrent()
        job1.cancel()

        val job2 = backgroundScope.launch { vm.finished.collect(second::add) }
        vm.start(); runCurrent()
        job2.cancel()

        assertEquals(1, session.startCalls)
        assertEquals(1, first.size)
        assertEquals(0, second.size)
    }
}
