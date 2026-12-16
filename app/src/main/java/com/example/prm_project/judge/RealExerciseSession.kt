package com.example.prm_project.judge

import android.os.SystemClock
import com.example.prm_project.model.CalibrationConfig
import com.example.prm_project.model.Chart
import com.example.prm_project.model.ChartItem
import com.example.prm_project.model.DetectionState
import com.example.prm_project.model.ExercisePhase
import com.example.prm_project.model.ExerciseRecord
import com.example.prm_project.model.ExerciseState
import com.example.prm_project.model.Grade
import com.example.prm_project.model.PoseFrame
import com.example.prm_project.model.TargetPose
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 포즈 인식 프레임으로 박자마다 판정하는 실제 세션. 박자 진행은 [FakeExerciseSession]과 같다.
 *
 * - 자세 박자는 `startedAtMs + beatTimeMs + poseLatencyOffsetMs` 시각에, 그 시각 이하인 가장 최근 프레임으로 판정한다.
 * - 쓸 프레임이 없거나 판정 시각보다 [MAX_FRAME_AGE_MS] 넘게 오래됐으면(카메라·인식이 멈춤)
 *   [DetectionState.SOFTWARE_LOSS]와 같게 처리한다.
 * - 박자는 `startedAtMs + beatTimeMs` 시각에 맞춰 시작한다. 처리 시간이 다음 박자로 쌓이지 않는다.
 * - 휴식 박자에는 판정하지 않는다.
 *
 * @param frames 포즈 인식 프레임. [com.example.prm_project.pose.PoseSource.frames]를 넘긴다.
 * @param poses 키는 [TargetPose.id]. 채보의 모든 poseId가 들어 있어야 한다.
 */
class RealExerciseSession(
    private val scope: CoroutineScope,
    private val frames: Flow<PoseFrame>,
    private val chart: Chart,
    private val poses: Map<String, TargetPose>,
    private val calibration: CalibrationConfig = CalibrationConfig(),
    private val clock: () -> Long = SystemClock::elapsedRealtime,
    private val today: () -> LocalDate = LocalDate::now,
) : ExerciseSession {

    private val _state = MutableStateFlow(ExerciseState.INITIAL)
    override val state: StateFlow<ExerciseState> = _state.asStateFlow()

    private val recentFrames = ArrayDeque<PoseFrame>()
    private var job: Job? = null
    private val gradeCounts = IntArray(Grade.entries.size)
    private var softwareFailCount = 0

    override fun start() {
        if (job != null) return
        chart.items.filterIsInstance<ChartItem.Pose>().forEach {
            check(it.poseId in poses) { "채보의 poseId '${it.poseId}'가 자세 목록에 없다" }
        }
        val beatMs = 60_000L / chart.bpm
        val itemIndexOfBeat = chart.items.flatMapIndexed { index, item -> List(item.beats) { index } }
        val startedAtMs = clock()
        _state.value = ExerciseState.INITIAL.copy(phase = ExercisePhase.PLAYING, startedAtMs = startedAtMs)
        // 추후 개선: 현재 혼자 운동 중 앱이 백그라운드로 가도(전화·홈 버튼) 이 타이머는 계속 돌아, 프레임 없는 박자가 전부 실패로 기록된다.
        //   계획: 대결의 onBackground 처럼 ON_STOP 에서 일시정지하고, 돌아오면 남은 박자부터 다시 시작한다.
        job = scope.launch {
            val collector = launch { frames.collect(::addFrame) }
            val judgeJobs = itemIndexOfBeat.mapIndexedNotNull { beat, chartIndex ->
                delay(startedAtMs + beat * beatMs - clock())
                enterBeat(beat, beat * beatMs, chartIndex)
            }
            val end = itemIndexOfBeat.size
            delay(startedAtMs + end * beatMs - clock())
            judgeJobs.joinAll()
            collector.cancel()
            _state.value = _state.value.copy(phase = ExercisePhase.FINISHED, beatIndex = end, beatTimeMs = end * beatMs)
        }
    }

    override fun stop(): ExerciseRecord {
        job?.cancel()
        return synchronized(gradeCounts) {
            ExerciseRecord(
                date = today(),
                durationSec = (_state.value.beatTimeMs / 1000).toInt(),
                judgedCount = gradeCounts.sum(),
                successCount = Grade.entries.sumOf { if (it.isSuccess) gradeCounts[it.ordinal] else 0 },
                softwareFailCount = softwareFailCount,
                gradeCounts = Grade.entries.associateWith { gradeCounts[it.ordinal] },
            )
        }
    }

    private fun addFrame(frame: PoseFrame) = synchronized(recentFrames) {
        recentFrames.addLast(frame)
        if (recentFrames.size > FRAME_BUFFER_SIZE) recentFrames.removeFirst()
    }

    private fun CoroutineScope.enterBeat(beat: Int, beatTimeMs: Long, chartIndex: Int): Job? {
        val item = chart.items[chartIndex]
        val phase = if (item is ChartItem.Pose) ExercisePhase.PLAYING else ExercisePhase.REST
        _state.update { it.copy(phase = phase, chartIndex = chartIndex, beatIndex = beat, beatTimeMs = beatTimeMs) }
        if (item !is ChartItem.Pose) return null
        return launch {
            delay(calibration.poseLatencyOffsetMs)
            judgeBeat(poses.getValue(item.poseId), beat, beatTimeMs)
        }
    }

    private suspend fun judgeBeat(pose: TargetPose, beat: Int, beatTimeMs: Long) {
        val judgeAtMs = _state.value.startedAtMs + beatTimeMs + calibration.poseLatencyOffsetMs
        val target = pose.copy(toleranceDeg = pose.toleranceDeg + calibration.toleranceOffsetDeg + LENIENT_TOLERANCE_DEG)
        val candidates = synchronized(recentFrames) {
            recentFrames.filter { it.timestampMs in judgeAtMs - MAX_FRAME_AGE_MS..judgeAtMs }.takeLast(JUDGE_FRAME_COUNT)
        }.ifEmpty { listOf(PoseFrame(emptyMap(), 1, 1, judgeAtMs, DetectionState.SOFTWARE_LOSS)) }
        val result = candidates.map { judge(it, target, beat, beatTimeMs) }.minBy { it.grade.ordinal }
        val context = currentCoroutineContext()
        synchronized(gradeCounts) {
            // stop()이 취소한 판정은 락을 늦게 얻더라도 집계에 넣지 않는다.
            context.ensureActive()
            gradeCounts[result.grade.ordinal]++
            if (result.recognitionFailed) softwareFailCount++
            _state.update { it.copy(lastResult = result, combo = if (result.grade.isSuccess) it.combo + 1 else 0) }
        }
    }

    private companion object {
        /** 판정에 쓰는 최근 프레임 수. 여러 장이면 그중 가장 좋은 등급을 쓴다. 30fps에서 약 0.17초라 박자에 살짝 늦거나 흔들려도 봐준다. */
        const val JUDGE_FRAME_COUNT = 5

        /** 자세 허용 오차에 모두 똑같이 더하는 값(°). 인식 오차와 카메라 각도를 너그럽게 봐준다. 대결도 두 사람에게 같다. */
        const val LENIENT_TOLERANCE_DEG = 10f

        /** 들고 있는 최근 프레임 수. 30fps에서 약 2초. */
        const val FRAME_BUFFER_SIZE = 60

        /** 판정 시각보다 이만큼 넘게 오래된 프레임은 쓰지 않는다. 30fps 몇 프레임과 인식 지연을 넉넉히 덮는 값. */
        const val MAX_FRAME_AGE_MS = 200L
    }
}
