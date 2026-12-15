package com.example.prm_project.ui.battle

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.prm_project.battle.BattleCommand
import com.example.prm_project.battle.BattleDriver
import com.example.prm_project.battle.FakeMatchConnection
import com.example.prm_project.battle.MatchConnection
import com.example.prm_project.model.ExerciseState
import com.example.prm_project.model.Grade
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** 디버그 가짜 운동의 등급 순서. */
enum class FakeGradeOrder(val label: String, val cycle: List<Grade>) {
    DEFAULT("기본", listOf(Grade.PERFECT, Grade.GREAT, Grade.BAD, Grade.MISS)),
    REVERSED("역순", listOf(Grade.MISS, Grade.BAD, Grade.GREAT, Grade.PERFECT)),
    PERFECT_ONLY("PERFECT만", listOf(Grade.PERFECT)),
}

/**
 * 대결 상태와 연결을 가진 액티비티 범위 ViewModel. 운동 화면은 저장이 시작되면 사라지므로 대결은 여기서 이어 간다.
 *
 * 운동 세션 명령은 화면이 [exerciseStartRequested], [stopRequest]를 보고 운동 ViewModel에 적용한다.
 * 프로세스가 종료됐다가 복원되면 새 인스턴스라 [match]가 null이고, 화면은 홈으로 돌아간다.
 */
class BattleViewModel(
    private val clock: () -> Long = SystemClock::elapsedRealtime,
    private val aiConnection: (CoroutineScope) -> MatchConnection = { FakeMatchConnection(it) },
) : ViewModel() {

    /** 진행 중인 대결 하나. */
    class Match(
        val workoutId: String,
        val driver: BattleDriver,
        val isAi: Boolean,
        val useFakeExercise: Boolean,
        val gradeOrder: FakeGradeOrder,
    )

    var match by mutableStateOf<Match?>(null)
        private set

    /** 디버그 빌드에서 카메라 대신 가짜 운동을 쓸지. */
    var useFakeExercise by mutableStateOf(false)
    var fakeGradeOrder by mutableStateOf(FakeGradeOrder.DEFAULT)

    /** 운동 세션을 시작해야 하면 true. 한 번 true가 되면 대결이 끝날 때까지 유지된다. */
    var exerciseStartRequested by mutableStateOf(false)
        private set

    /** 운동을 중간에 멈춰야 하면 기록 저장 여부. 멈출 필요가 없으면 null. */
    var stopRequest by mutableStateOf<Boolean?>(null)
        private set

    /** 운동 기록을 저장하거나 버리는 처리가 끝났으면 true. 결과 화면으로 넘어가는 조건이다. */
    var recordHandled by mutableStateOf(false)
        private set

    /** 운동 기록을 저장할지. 완주했거나 상대가 기권했으면 true, 내가 기권했으면 false. */
    val saveRecord: Boolean get() = stopRequest ?: true

    private var attached: StateFlow<ExerciseState>? = null
    private var exerciseJob: Job? = null

    /** AI 상대와 새 대결을 시작하고 운동 ID를 돌려준다. */
    fun startAiMatch(): String {
        endMatch()
        exerciseStartRequested = false
        stopRequest = null
        recordHandled = false
        val workoutId = UUID.randomUUID().toString()
        val connection = aiConnection(viewModelScope)
        val driver = BattleDriver(viewModelScope, connection, clock, ::onExerciseCommand)
        match = Match(workoutId, driver, isAi = true, useFakeExercise, fakeGradeOrder)
        return workoutId
    }

    /** 운동 세션 상태를 이 ViewModel의 수집기 하나로 받는다. 같은 세션을 다시 붙이면 무시한다. */
    fun attachExercise(states: StateFlow<ExerciseState>) {
        if (attached === states) return
        attached = states
        exerciseJob?.cancel()
        exerciseJob = viewModelScope.launch { states.collect { match?.driver?.onExerciseState(it) } }
    }

    fun onCountdownDone() {
        match?.driver?.onCountdownDone()
    }

    fun onBackground(inBackground: Boolean) {
        match?.driver?.onBackground(inBackground)
    }

    /** 확인창에서 나가기를 골랐다. */
    fun leave() {
        match?.driver?.leave()
    }

    /** 운동 기록을 저장했거나 버렸다. */
    fun markRecordHandled() {
        recordHandled = true
    }

    /** 대결을 정리한다. 끝나지 않았으면 나가기를 먼저 보낸다. 연결은 남은 쓰기가 끝난 뒤 드라이버가 닫는다. */
    fun endMatch() {
        match?.driver?.leave()
        match = null
        exerciseJob?.cancel()
        exerciseJob = null
        attached = null
    }

    private fun onExerciseCommand(command: BattleCommand) {
        when (command) {
            BattleCommand.StartExercise -> exerciseStartRequested = true
            is BattleCommand.StopExercise -> if (stopRequest == null) stopRequest = command.saveRecord
            else -> Unit
        }
    }
}
