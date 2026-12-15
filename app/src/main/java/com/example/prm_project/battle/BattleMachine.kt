package com.example.prm_project.battle

import com.example.prm_project.model.ExercisePhase
import com.example.prm_project.model.ExerciseState

/** 대결 진행 단계. */
enum class BattlePhase {
    /** 운동 화면의 카운트다운 중. */
    COUNTDOWN,

    /** 카운트다운이 끝나 `ready`를 보냈고 시작을 기다리는 중("상대를 기다리는 중"). */
    WAITING_START,

    /** 운동 중. */
    PLAYING,

    /** 내 운동은 끝났고 서버에서 결과가 확인되기를 기다리는 중("상대를 기다리는 중"). */
    WAITING_RESULT,

    /** 승패가 정해짐. */
    DECIDED,

    /** 연결이 돌아오지 않아 결과를 확인할 수 없음. */
    UNCONFIRMED,

    /** 내가 나감. */
    LEFT,

    /** 시작 전에 방이 닫히거나 상대가 나감. */
    CANCELLED,
}

/** 시작 전에 대결이 취소된 이유. */
enum class CancelReason { ROOM_CLOSED, OPPONENT_LEFT }

/** 화면에 보여 줄 대결 상태. */
data class BattleState(
    val phase: BattlePhase = BattlePhase.COUNTDOWN,
    val myScore: Int = 0,
    val myCombo: Int = 0,
    val opponentScore: Int = 0,
    val opponentCombo: Int = 0,
    /** 내 기기가 서버와 끊겨 "연결 확인 중"을 보여 줄 때 true. */
    val connectionLost: Boolean = false,
    val outcome: MatchOutcome? = null,
    val cancelReason: CancelReason? = null,
    val recognitionFailCount: Int = 0,
    val judgedCount: Int = 0,
)

/** 상태 기계가 내보내는 명령. [Write]는 연결로 보내고, 나머지는 운동 세션에 적용한다. */
sealed interface BattleCommand {
    sealed interface Write : BattleCommand

    data object SendReady : Write
    data object StartPlaying : Write
    data class SendProgress(val progress: Progress) : Write
    data class FinishRun(val progress: Progress) : Write
    data object CloseMatch : Write
    data class ClaimOpponentDropped(val progress: Progress) : Write
    data class Leave(val forfeit: Boolean) : Write

    /** 운동 세션을 시작한다. 대결마다 한 번만 나온다. */
    data object StartExercise : BattleCommand

    /** 운동 세션을 중간에 멈춘다. [saveRecord]가 false면 기록을 저장하지 않는다. */
    data class StopExercise(val saveRecord: Boolean) : BattleCommand
}

/**
 * 대결 진행 규칙. Firebase와 코루틴 없이 입력을 받아 [state]를 바꾸고 명령 목록을 돌려준다.
 *
 * - 쓰기 명령을 실행한 쪽은 결과를 [onWriteDone]으로 알려야 한다. 승패는 내 쓰기가 모두 끝난 뒤에만 정한다.
 * - 시계는 주입받는다. 시간 경과는 [onTick]으로 확인한다.
 * - 같은 스레드에서만 부른다.
 */
class BattleMachine(
    private val myUid: String,
    private val isHost: Boolean,
    private val clock: () -> Long,
) {
    var state = BattleState()
        private set

    /** 더 진행할 것이 없으면 true. */
    val isOver: Boolean
        get() = state.phase in TERMINAL

    /** 아직 완료 결과를 받지 못한 내 쓰기 수. */
    var pendingWrites = 0
        private set

    private val score = BattleScore()
    private val out = mutableListOf<BattleCommand>()

    private var room: RoomSnapshot? = null
    private var roomSeen = false
    private var serverConnected = false
    private var disconnectedAt: Long? = null
    private var reconnectedAt = Long.MIN_VALUE
    private var startRequested = false
    private var exerciseStarted = false
    private var playingSeenAt = Long.MIN_VALUE
    private var runEndedAt: Long? = null
    private var claimSent = false
    private var closeSent = false
    private var background = false
    private var lastSent: Progress? = null
    private var myBeat = 0
    private var opponentBeat: Int? = null
    private var opponentBeatAt = Long.MIN_VALUE
    private var opponentSeenConnected = false

    /** 운동 화면의 카운트다운이 끝났다. */
    fun onCountdownDone(): List<BattleCommand> = step {
        if (state.phase == BattlePhase.COUNTDOWN) {
            state = state.copy(phase = BattlePhase.WAITING_START)
            write(BattleCommand.SendReady)
        }
    }

    /** 방 리스너가 새 값을 받았다. null이면 방이 지워졌다. */
    fun onRoom(snapshot: RoomSnapshot?): List<BattleCommand> = step {
        if (snapshot != null) roomSeen = true
        room = snapshot
        val opponent = snapshot?.let(::opponentOf) ?: return@step
        if (opponent.connected) opponentSeenConnected = true
        if (opponent.beatIndex != opponentBeat) {
            opponentBeat = opponent.beatIndex
            opponentBeatAt = clock()
        }
        state = state.copy(opponentScore = opponent.score, opponentCombo = opponent.combo)
    }

    /** 내 기기의 서버 연결(`.info/connected`)이 바뀌었다. */
    fun onServerConnected(connected: Boolean): List<BattleCommand> = step {
        if (connected == serverConnected) return@step
        serverConnected = connected
        if (connected) {
            reconnectedAt = clock()
            disconnectedAt = null
        } else {
            disconnectedAt = clock()
        }
        state = state.copy(connectionLost = !connected)
    }

    /**
     * 운동 세션의 상태. 마지막 상태에는 마지막 판정과 FINISHED가 함께 오므로 판정을 먼저 반영하고 phase를 본다.
     */
    fun onExerciseState(exercise: ExerciseState): List<BattleCommand> = step {
        if (!exerciseStarted || runEndedAt != null || isOver) return@step
        exercise.lastResult?.let { if (score.apply(it)) updateMyScore() }
        myBeat = maxOf(myBeat, exercise.beatIndex)
        if (exercise.phase == ExercisePhase.FINISHED) {
            runEndedAt = clock()
            state = state.copy(phase = BattlePhase.WAITING_RESULT)
            if (room?.status == RoomStatus.PLAYING) {
                lastSent = progress()
                write(BattleCommand.FinishRun(progress()))
            }
        } else {
            sendProgressIfChanged()
        }
    }

    /** 앱이 백그라운드로 가거나 돌아왔다. 백그라운드에서는 진행 값을 보내지 않는다. 화면 회전은 백그라운드가 아니다. */
    fun onBackground(inBackground: Boolean): List<BattleCommand> = step {
        background = inBackground
        if (!inBackground) {
            lastSent = null
            sendProgressIfChanged()
        }
    }

    /** 시간 경과를 확인한다. */
    fun onTick(): List<BattleCommand> = step {}

    /** 확인창에서 나가기를 골랐다(종료 버튼, 뒤로 가기). */
    fun onLeave(): List<BattleCommand> = step {
        if (isOver) return@step
        val running = exerciseStarted && runEndedAt == null
        write(BattleCommand.Leave(forfeit = running && room?.status == RoomStatus.PLAYING))
        if (running) stopExercise(saveRecord = false)
        state = state.copy(phase = BattlePhase.LEFT)
    }

    /** 쓰기 명령 하나가 끝났다. [accepted]는 서버가 받아들였는지다. */
    fun onWriteDone(command: BattleCommand.Write, accepted: Boolean): List<BattleCommand> = step {
        pendingWrites--
        if (command == BattleCommand.StartPlaying) {
            if (accepted) beginExercise() else startRequested = false
        }
    }

    private inline fun step(block: () -> Unit): List<BattleCommand> {
        block()
        evaluate()
        return out.toList().also { out.clear() }
    }

    private fun evaluate() {
        if (isOver) return
        val current = room
        if (current == null) {
            if (roomSeen) cancel(CancelReason.ROOM_CLOSED)
            return
        }
        val me = current.players[myUid]
        val opponent = opponentOf(current)
        when (current.status) {
            RoomStatus.WAITING -> {
                if (opponent != null && opponentSeenConnected && !opponent.connected) {
                    cancel(CancelReason.OPPONENT_LEFT)
                    return
                }
                val bothReady = me != null && opponent != null &&
                    me.ready && me.connected && opponent.ready && opponent.connected
                if (isHost && bothReady && serverConnected && !startRequested && state.phase == BattlePhase.WAITING_START) {
                    startRequested = true
                    write(BattleCommand.StartPlaying)
                }
            }
            RoomStatus.PLAYING -> {
                // 방장은 status=playing 쓰기의 성공 콜백에서 시작한다. 리스너에 먼저 보이는 값으로는 시작하지 않는다.
                if (!isHost && state.phase == BattlePhase.WAITING_START) beginExercise()
                if (!exerciseStarted) return
                checkOpponentStall(opponent)
                if (me?.finished == true && opponent?.finished == true && !closeSent) {
                    closeSent = true
                    write(BattleCommand.CloseMatch)
                }
            }
            RoomStatus.FINISHED -> if (pendingWrites == 0) {
                decide(me, opponent)
                return
            }
        }
        checkUnconfirmed()
    }

    private fun beginExercise() {
        if (exerciseStarted || isOver) return
        exerciseStarted = true
        playingSeenAt = clock()
        state = state.copy(phase = BattlePhase.PLAYING)
        out += BattleCommand.StartExercise
    }

    private fun checkOpponentStall(opponent: PlayerSnapshot?) {
        if (opponent == null || opponent.finished || claimSent || !serverConnected) return
        val since = maxOf(opponentBeatAt, playingSeenAt, reconnectedAt)
        if (clock() - since < BattleRules.OPPONENT_STALL_MS) return
        claimSent = true
        write(BattleCommand.ClaimOpponentDropped(progress()))
        if (runEndedAt == null) stopExercise(saveRecord = true)
        state = state.copy(phase = BattlePhase.WAITING_RESULT)
    }

    private fun checkUnconfirmed() {
        val endedAt = runEndedAt ?: return
        val lostAt = disconnectedAt ?: return
        if (clock() - maxOf(endedAt, lostAt) >= BattleRules.RESULT_WAIT_MS) {
            state = state.copy(phase = BattlePhase.UNCONFIRMED)
        }
    }

    private fun decide(me: PlayerSnapshot?, opponent: PlayerSnapshot?) {
        val outcome = if (me != null && opponent != null) decideOutcome(me, opponent) else MatchOutcome.VOID
        if (exerciseStarted && runEndedAt == null) stopExercise(saveRecord = outcome != MatchOutcome.LOSE)
        state = state.copy(
            phase = BattlePhase.DECIDED,
            outcome = outcome,
            opponentScore = opponent?.score ?: state.opponentScore,
            opponentCombo = opponent?.combo ?: state.opponentCombo,
        )
    }

    private fun cancel(reason: CancelReason) {
        if (exerciseStarted && runEndedAt == null) stopExercise(saveRecord = false)
        state = state.copy(phase = BattlePhase.CANCELLED, cancelReason = reason)
    }

    private fun stopExercise(saveRecord: Boolean) {
        runEndedAt = clock()
        out += BattleCommand.StopExercise(saveRecord)
    }

    private fun sendProgressIfChanged() {
        if (background || room?.status != RoomStatus.PLAYING) return
        val progress = progress()
        if (progress == lastSent) return
        lastSent = progress
        write(BattleCommand.SendProgress(progress))
    }

    private fun write(command: BattleCommand.Write) {
        pendingWrites++
        out += command
    }

    private fun updateMyScore() {
        state = state.copy(
            myScore = score.score,
            myCombo = score.combo,
            recognitionFailCount = score.recognitionFailCount,
            judgedCount = score.judgedCount,
        )
    }

    private fun progress() = Progress(score.score, score.combo, myBeat)

    private fun opponentOf(snapshot: RoomSnapshot): PlayerSnapshot? =
        snapshot.players.entries.firstOrNull { it.key != myUid }?.value

    private companion object {
        val TERMINAL = setOf(BattlePhase.DECIDED, BattlePhase.UNCONFIRMED, BattlePhase.LEFT, BattlePhase.CANCELLED)
    }
}
