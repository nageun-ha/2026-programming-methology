package com.example.prm_project.ui.exercise

import com.example.prm_project.judge.*
import com.example.prm_project.model.*
import java.time.LocalDate
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class ExerciseViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val today = LocalDate.of(2026, 11, 30)

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    private class CountingSession(private val delegate: ExerciseSession) : ExerciseSession by delegate {
        var startCalls = 0
        var stopCalls = 0
        override fun start() { startCalls++; delegate.start() }
        override fun stop(): ExerciseRecord = delegate.stop().also { stopCalls++ }
    }

    private fun newViewModel(): Pair<ExerciseViewModel, CountingSession> {
        lateinit var session: CountingSession
        val vm = ExerciseViewModel(FakeExerciseSession.DEFAULT_CHART) { scope, chart ->
            CountingSession(FakeExerciseSession(scope, clock = { 0L }, today = { today }, chart = chart)).also { session = it }
        }
        return vm to session
    }

    @Test
    fun `종료 중복 호출과 FINISHED 동시 도달에서도 stop과 finished는 1회만 전달된다`() = runTest(dispatcher) {
        val (vm1, s1) = newViewModel()
        val rec1 = async { vm1.finished.first() }
        vm1.start(); advanceTimeBy(2_000L); runCurrent()
        vm1.finish(); vm1.finish(); runCurrent()
        assertEquals(1, s1.stopCalls)
        rec1.await()

        val (vm2, s2) = newViewModel()
        val rec2 = async { vm2.finished.first() }
        vm2.start(); advanceUntilIdle()
        assertEquals(ExercisePhase.FINISHED, vm2.state.value.phase)
        vm2.finish(); runCurrent()
        assertEquals(1, s2.stopCalls)
        rec2.await()
    }

    @Test
    fun `시작 전 finish 선행 호출과 종료 후 회전 재수집에서도 재시작이나 중복 전달이 없다`() = runTest(dispatcher) {
        val (preVm, preSession) = newViewModel()
        preVm.finish(); preVm.start(); runCurrent()
        assertEquals(0, preSession.startCalls)

        val (vm, session) = newViewModel()
        val first = mutableListOf<ExerciseRecord>()
        val second = mutableListOf<ExerciseRecord>()
        val job1 = backgroundScope.launch { vm.finished.collect(first::add) }
        vm.start(); vm.finish(); runCurrent(); job1.cancel()
        backgroundScope.launch { vm.finished.collect(second::add) }
        vm.start(); runCurrent()
        assertEquals(1, session.startCalls)
        assertEquals(1, first.size)
        assertEquals(0, second.size)
    }

    @Test
    fun `보정 오프셋이 한 박자보다 길어도 마지막 박자 판정이 빠지지 않고 시작 예외도 안전히 종료된다`() = runTest(dispatcher) {
        val poses = mapOf("a" to TargetPose("a", "A", emptyMap(), 10f))
        val vm = ExerciseViewModel(Chart(60, listOf(ChartItem.Pose("a", 2)))) { scope, c ->
            RealExerciseSession(scope, emptyFlow(), c, poses, CalibrationConfig(poseLatencyOffsetMs = 1_500L), { testScheduler.currentTime }, { today })
        }
        val rec = async { vm.finished.first() }
        vm.start()
        assertEquals(2, rec.await().judgedCount)

        val badVm = ExerciseViewModel(Chart(60, listOf(ChartItem.Pose("missing", 1)))) { scope, c ->
            RealExerciseSession(scope, emptyFlow(), c, emptyMap(), clock = { 0L }, today = { today })
        }
        val badRec = async { badVm.finished.first() }
        badVm.start()
        assertEquals(0, badRec.await().judgedCount)
    }

    @Test
    fun `콤보는 세션이 판정마다 직접 세어 휴식 중 유지되고 MISS에서 초기화된다`() = runTest(dispatcher) {
        val (vm, _) = newViewModel()
        val combos = mutableListOf<Int>()
        vm.start()
        for (beat in 0..7) {
            if (beat > 0) advanceTimeBy(1_000L)
            runCurrent()
            combos.add(vm.state.value.combo)
        }
        assertEquals(listOf(1, 2, 0, 0, 1, 2, 2, 2), combos)
        vm.finish()
    }

    @Test
    fun `RealExerciseSession은 판정 결과에 따라 박자별 콤보를 갱신한다`() = runTest(dispatcher) {
        val frames = MutableSharedFlow<PoseFrame>(extraBufferCapacity = 8)
        val poses = mapOf("a" to TargetPose("a", "A", emptyMap(), 10f))
        val real = RealExerciseSession(backgroundScope, frames, Chart(60, listOf(ChartItem.Pose("a", 4))), poses, clock = { testScheduler.currentTime }, today = { today })
        real.start()
        runCurrent()
        val t0 = real.state.value.startedAtMs
        val detections = listOf(DetectionState.SOFTWARE_LOSS, DetectionState.SOFTWARE_LOSS, DetectionState.USER_CAUSED_LOSS, DetectionState.SOFTWARE_LOSS)
        detections.forEachIndexed { beat, d -> frames.tryEmit(PoseFrame(emptyMap(), 1, 1, t0 + beat * 1_000L, d)) }
        val combos = (0..3).map { beat -> if (beat > 0) advanceTimeBy(1_000L); runCurrent(); real.state.value.combo }
        assertEquals(listOf(1, 2, 0, 1), combos)
        real.stop()
    }
}
