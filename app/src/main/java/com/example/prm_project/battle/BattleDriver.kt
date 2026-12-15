package com.example.prm_project.battle

import com.example.prm_project.model.ExerciseState
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * [BattleMachine]을 [MatchConnection]에 잇는다. 연결의 흐름을 기계에 넣고, 쓰기 명령을 실행해 결과를 돌려준다.
 * 운동 세션 명령([BattleCommand.StartExercise], [BattleCommand.StopExercise])은 [onExerciseCommand]로 넘긴다.
 *
 * [scope]는 한 스레드에서 도는 곳이어야 한다(앱에서는 viewModelScope).
 */
class BattleDriver(
    parentScope: CoroutineScope,
    private val connection: MatchConnection,
    clock: () -> Long,
    private val onExerciseCommand: (BattleCommand) -> Unit,
) {
    /** 대결이 끝나고 쓰기도 모두 끝나면 취소해 수집과 시계를 멈춘다. */
    private val job = SupervisorJob(parentScope.coroutineContext[Job])
    private val scope = CoroutineScope(parentScope.coroutineContext + job)
    private val machine = BattleMachine(connection.myUid, connection.isHost, clock)
    private val _state = MutableStateFlow(machine.state)
    val state: StateFlow<BattleState> = _state.asStateFlow()
    private var closed = false

    init {
        scope.launch { connection.serverConnected.collect { apply(machine.onServerConnected(it)) } }
        scope.launch { connection.room.collect { apply(machine.onRoom(it)) } }
        scope.launch {
            while (!machine.isOver) {
                delay(TICK_MS)
                apply(machine.onTick())
            }
        }
    }

    fun onCountdownDone() = apply(machine.onCountdownDone())

    fun onExerciseState(exercise: ExerciseState) = apply(machine.onExerciseState(exercise))

    fun onBackground(inBackground: Boolean) = apply(machine.onBackground(inBackground))

    fun leave() = apply(machine.onLeave())

    private fun apply(commands: List<BattleCommand>) {
        _state.value = machine.state
        for (command in commands) {
            if (command is BattleCommand.Write) {
                scope.launch {
                    val accepted = try {
                        connection.execute(command)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        false
                    }
                    apply(machine.onWriteDone(command, accepted))
                }
            } else {
                onExerciseCommand(command)
            }
        }
        if (machine.isOver && machine.pendingWrites == 0 && !closed) {
            closed = true
            connection.close()
            job.cancel()
        }
    }

    private companion object {
        const val TICK_MS = 250L
    }
}
