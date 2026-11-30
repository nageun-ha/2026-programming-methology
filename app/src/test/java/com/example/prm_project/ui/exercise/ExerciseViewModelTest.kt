package com.example.prm_project.ui.exercise

import com.example.prm_project.judge.ExerciseSession
import com.example.prm_project.judge.FakeExerciseSession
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
        var stopCalls = 0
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
    fun `정지 버튼을 여러 번 눌러도 stop과 finished는 한 번만 전달된다`() = runTest(dispatcher) {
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
    fun `FINISHED 도달과 정지 버튼이 겹쳐도 stop과 finished는 한 번만 전달된다`() = runTest(dispatcher) {
        val (vm, session) = newViewModel()
        val received = mutableListOf<ExerciseRecord>()
        val job = backgroundScope.launch { vm.finished.collect(received::add) }

        vm.start()
        advanceTimeBy(11_000L); vm.finish(); runCurrent()

        assertEquals(1, session.stopCalls)
        assertEquals(1, received.size)
        job.cancel()
    }

    @Test
    fun `finished를 받은 뒤 회전처럼 다시 수집해도 중복 전달되지 않는다`() = runTest(dispatcher) {
        val (vm, _) = newViewModel()
        val first = mutableListOf<ExerciseRecord>()
        val second = mutableListOf<ExerciseRecord>()

        val job1 = backgroundScope.launch { vm.finished.collect(first::add) }
        vm.start(); vm.finish(); runCurrent()
        job1.cancel()

        val job2 = backgroundScope.launch { vm.finished.collect(second::add) }
        runCurrent()
        job2.cancel()

        assertEquals(1, first.size)
        assertEquals(0, second.size)
    }
}
