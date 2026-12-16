package com.example.prm_project.ui.exercise

import androidx.lifecycle.*
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import android.os.SystemClock
import com.example.prm_project.judge.ExerciseSession
import com.example.prm_project.judge.FollowMotion
import com.example.prm_project.model.*
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

/** 운동 화면 ViewModel. [ExerciseSession] 상태를 노출하고 종료 시 기록을 한 번만 전달한다. */
class ExerciseViewModel(
    val chart: Chart,
    createSession: (CoroutineScope, Chart) -> ExerciseSession,
) : ViewModel() {
    private val session = createSession(viewModelScope, chart)
    val state: StateFlow<ExerciseState> = session.state
    val totalBeats: Int = chart.items.sumOf { it.beats }

    /**
     * 하단 자세 비교 칸의 "나". 카메라 인식(무릎 아래 잘림, 인식 흔들림)과 상관없이 채보를 따라 자연스럽게 움직인다.
     * 판정은 여기와 상관없이 카메라 프레임으로 한다.
     */
    private val motion = FollowMotion(chart, Random.nextLong())
    val followFrames: Flow<PoseFrame> = flow {
        while (true) {
            val now = SystemClock.elapsedRealtime()
            val startedAt = state.value.startedAtMs
            emit(motion.frameAt(if (startedAt == 0L) null else now - startedAt, now))
            delay(FOLLOW_FRAME_MS)
        }
    }

    private var stopped = false
    private val _finished = Channel<ExerciseRecord>(Channel.BUFFERED)
    val finished: Flow<ExerciseRecord> = _finished.receiveAsFlow()

    init {
        viewModelScope.launch {
            state.first { it.phase == ExercisePhase.FINISHED }
            finish()
        }
    }

    @Synchronized
    fun start() {
        if (!stopped) runCatching { session.start() }.onFailure { finish() }
    }

    @Synchronized
    fun finish() {
        if (stopped) return
        stopped = true
        _finished.trySend(session.stop())
    }

    companion object {
        /** 약 30fps. */
        private const val FOLLOW_FRAME_MS = 33L

        fun factory(chart: Chart, createSession: (CoroutineScope, Chart) -> ExerciseSession): ViewModelProvider.Factory =
            viewModelFactory { initializer { ExerciseViewModel(chart, createSession) } }
    }
}
