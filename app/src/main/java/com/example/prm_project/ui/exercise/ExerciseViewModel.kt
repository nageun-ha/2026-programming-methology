package com.example.prm_project.ui.exercise

import androidx.lifecycle.*
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.prm_project.judge.ExerciseSession
import com.example.prm_project.model.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

/** 성공 등급([Grade.isSuccess])이면 콤보를 1 늘리고, 실패 등급이면 0으로 초기화한다. */
internal fun nextCombo(current: Int, grade: Grade): Int = if (grade.isSuccess) current + 1 else 0

/** 운동 화면 ViewModel. [ExerciseSession] 상태를 노출하고 종료 시 기록을 한 번만 전달한다. */
class ExerciseViewModel(
    val chart: Chart,
    createSession: (CoroutineScope, Chart) -> ExerciseSession,
) : ViewModel() {
    private val session = createSession(viewModelScope, chart)
    val state: StateFlow<ExerciseState> = session.state
    val totalBeats: Int = chart.items.sumOf { it.beats }

    private val _combo = MutableStateFlow(0)
    val combo: StateFlow<Int> = _combo.asStateFlow()

    private var stopped = false
    private val _finished = Channel<ExerciseRecord>(Channel.BUFFERED)
    val finished: Flow<ExerciseRecord> = _finished.receiveAsFlow()

    init {
        viewModelScope.launch {
            var lastBeat = -1
            state.collect { s ->
                val res = s.lastResult
                if (res != null && res.beatIndex > lastBeat) {
                    lastBeat = res.beatIndex
                    _combo.value = nextCombo(_combo.value, res.grade)
                }
            }
        }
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
        fun factory(chart: Chart, createSession: (CoroutineScope, Chart) -> ExerciseSession): ViewModelProvider.Factory =
            viewModelFactory { initializer { ExerciseViewModel(chart, createSession) } }
    }
}
