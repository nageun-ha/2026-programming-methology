package com.example.prm_project.battle

import com.example.prm_project.battle.BattleCommand.ClaimOpponentDropped
import com.example.prm_project.battle.BattleCommand.CloseMatch
import com.example.prm_project.battle.BattleCommand.FinishRun
import com.example.prm_project.battle.BattleCommand.Leave
import com.example.prm_project.battle.BattleCommand.StartExercise
import com.example.prm_project.battle.BattleCommand.StartPlaying
import com.example.prm_project.battle.BattleCommand.StopExercise
import com.example.prm_project.model.ExercisePhase
import com.example.prm_project.model.ExerciseState
import com.example.prm_project.model.Grade
import com.example.prm_project.model.JudgeResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BattleMachineTest {
    private class Harness(host: Boolean) {
        var now = 1_000L
        val myUid = if (host) HOST else GUEST
        val otherUid = if (host) GUEST else HOST
        val machine = BattleMachine(myUid, host) { now }
        val log = mutableListOf<BattleCommand>()
        val pending = mutableListOf<BattleCommand.Write>()
        var me = PlayerSnapshot(connected = true)
        var other = PlayerSnapshot(connected = true)
        var status = RoomStatus.WAITING

        fun feed(commands: List<BattleCommand>) {
            log += commands
            pending += commands.filterIsInstance<BattleCommand.Write>()
        }

        fun ackAll(accepted: Boolean = true) {
            while (pending.isNotEmpty()) feed(machine.onWriteDone(pending.removeAt(0), accepted))
        }

        fun ack(command: BattleCommand.Write, accepted: Boolean = true) {
            pending.remove(command)
            feed(machine.onWriteDone(command, accepted))
        }

        fun publish() = feed(machine.onRoom(RoomSnapshot(HOST, GUEST, status, mapOf(myUid to me, otherUid to other))))

        fun advance(ms: Long) {
            now += ms
            feed(machine.onTick())
        }

        fun exercise(beat: Int, grade: Grade? = null, phase: ExercisePhase = ExercisePhase.PLAYING) {
            val result = grade?.let { JudgeResult("squat", it, recognitionFailed = false, beatIndex = beat, elapsedMs = 0L) }
            feed(machine.onExerciseState(ExerciseState(phase, 0, beat, 0L, beat * 1_000L, result)))
        }

        /** 두 사람이 준비를 마치고 운동을 시작한 상태로 만든다. */
        fun startMatch() {
            feed(machine.onServerConnected(true))
            publish()
            feed(machine.onCountdownDone())
            me = me.copy(ready = true)
            other = other.copy(ready = true)
            publish()
            if (pending.contains(StartPlaying)) {
                status = RoomStatus.PLAYING
                publish()
                ackAll()
            } else {
                ackAll()
                status = RoomStatus.PLAYING
                publish()
            }
        }

        fun count(command: BattleCommand) = log.count { it == command }
    }

    @Test
    fun `방장은 playing이 리스너에 먼저 보여도 쓰기 성공 콜백 뒤에 한 번만 시작한다`() {
        val h = Harness(host = true)
        h.feed(h.machine.onServerConnected(true))
        h.publish()
        h.feed(h.machine.onCountdownDone())
        assertEquals(BattlePhase.WAITING_START, h.machine.state.phase)
        h.ackAll()

        h.me = h.me.copy(ready = true)
        h.other = h.other.copy(ready = true)
        h.publish()
        assertEquals(1, h.count(StartPlaying))

        h.status = RoomStatus.PLAYING
        h.publish()
        assertEquals(0, h.count(StartExercise))

        h.ack(StartPlaying)
        h.publish()
        assertEquals(1, h.count(StartExercise))
        assertEquals(1, h.count(StartPlaying))
        assertEquals(BattlePhase.PLAYING, h.machine.state.phase)
    }

    @Test
    fun `방장은 상대가 준비되지 않았거나 내가 끊겨 있으면 시작하지 않는다`() {
        val h = Harness(host = true)
        h.publish()
        h.feed(h.machine.onCountdownDone())
        h.me = h.me.copy(ready = true)
        h.other = h.other.copy(ready = true)
        h.publish()
        assertEquals(0, h.count(StartPlaying))

        h.other = h.other.copy(ready = false)
        h.publish()
        h.feed(h.machine.onServerConnected(true))
        assertEquals(0, h.count(StartPlaying))

        h.other = h.other.copy(ready = true)
        h.publish()
        assertEquals(1, h.count(StartPlaying))
    }

    @Test
    fun `손님은 playing을 받은 뒤 한 번만 시작한다`() {
        val h = Harness(host = false)
        h.startMatch()
        h.publish()
        h.publish()
        assertEquals(1, h.count(StartExercise))
        assertEquals(0, h.count(StartPlaying))
    }

    @Test
    fun `마지막 상태의 판정을 먼저 반영하고 완주 값을 한 번에 보낸다`() {
        val h = Harness(host = true)
        h.startMatch()
        h.exercise(0, Grade.PERFECT)
        h.exercise(1, Grade.GREAT, ExercisePhase.FINISHED)
        h.exercise(1, Grade.GREAT, ExercisePhase.FINISHED)

        val finishes = h.log.filterIsInstance<FinishRun>()
        assertEquals(listOf(FinishRun(Progress(score = 5, combo = 2, beatIndex = 1))), finishes)
        assertEquals(BattlePhase.WAITING_RESULT, h.machine.state.phase)
    }

    @Test
    fun `휴식 박자도 박자 번호를 보낸다`() {
        val h = Harness(host = true)
        h.startMatch()
        h.exercise(0)
        h.exercise(1)
        h.exercise(1)
        val sent = h.log.filterIsInstance<BattleCommand.SendProgress>().map { it.progress.beatIndex }
        assertEquals(listOf(0, 1), sent.distinct())
        assertEquals(1, sent.count { it == 1 })
    }

    @Test
    fun `상대 박자 번호가 5초 동안 그대로면 상대 기권패로 처리하고 내 기록은 저장한다`() {
        val h = Harness(host = true)
        h.startMatch()
        h.advance(4_999L)
        assertEquals(0, h.log.count { it is ClaimOpponentDropped })

        h.advance(1L)
        assertEquals(1, h.log.count { it is ClaimOpponentDropped })
        assertEquals(1, h.count(StopExercise(saveRecord = true)))

        h.advance(5_000L)
        assertEquals(1, h.log.count { it is ClaimOpponentDropped })
    }

    @Test
    fun `상대 박자 번호가 바뀌면 5초를 다시 센다`() {
        val h = Harness(host = true)
        h.startMatch()
        h.advance(4_000L)
        h.other = h.other.copy(beatIndex = 4)
        h.publish()
        h.advance(4_000L)
        assertEquals(0, h.log.count { it is ClaimOpponentDropped })
    }

    @Test
    fun `내가 끊겼을 때는 상대를 기권 처리하지 않고 다시 연결된 때부터 5초를 센다`() {
        val h = Harness(host = true)
        h.startMatch()
        h.feed(h.machine.onServerConnected(false))
        assertTrue(h.machine.state.connectionLost)
        repeat(80) { h.advance(250L) }
        assertEquals(0, h.log.count { it is ClaimOpponentDropped })
        assertEquals(BattlePhase.PLAYING, h.machine.state.phase)

        h.feed(h.machine.onServerConnected(true))
        assertFalse(h.machine.state.connectionLost)
        h.advance(4_999L)
        assertEquals(0, h.log.count { it is ClaimOpponentDropped })
        h.advance(1L)
        assertEquals(1, h.log.count { it is ClaimOpponentDropped })
    }

    @Test
    fun `먼저 끝낸 상대가 앱을 닫아도 기권이 아니고 내가 끝내면 점수로 정한다`() {
        val h = Harness(host = false)
        h.startMatch()
        h.other = h.other.copy(finished = true, connected = false, score = 2, beatIndex = 47)
        h.publish()
        h.advance(20_000L)
        assertEquals(0, h.log.count { it is ClaimOpponentDropped })

        h.exercise(46, Grade.PERFECT, ExercisePhase.FINISHED)
        h.me = h.me.copy(finished = true, score = 3, beatIndex = 46)
        h.publish()
        assertEquals(1, h.count(CloseMatch))

        h.status = RoomStatus.FINISHED
        h.publish()
        assertNull(h.machine.state.outcome)
        h.ackAll()
        assertEquals(BattlePhase.DECIDED, h.machine.state.phase)
        assertEquals(MatchOutcome.WIN, h.machine.state.outcome)
    }

    @Test
    fun `finished가 이미 써져서 거부돼도 무시하고 서버 값으로 정한다`() {
        val h = Harness(host = true)
        h.startMatch()
        h.exercise(1, Grade.MISS, ExercisePhase.FINISHED)
        h.me = h.me.copy(finished = true)
        h.other = h.other.copy(finished = true, score = 0)
        h.publish()
        h.status = RoomStatus.FINISHED
        h.publish()
        h.ackAll(accepted = false)
        assertEquals(MatchOutcome.DRAW, h.machine.state.outcome)
    }

    @Test
    fun `상대가 기권하면 내 운동을 끝내고 기록을 저장하며 내가 이긴다`() {
        val h = Harness(host = true)
        h.startMatch()
        h.exercise(3, Grade.PERFECT)
        h.ackAll()
        h.other = h.other.copy(connected = false)
        h.status = RoomStatus.FINISHED
        h.publish()
        assertEquals(1, h.count(StopExercise(saveRecord = true)))
        assertEquals(MatchOutcome.WIN, h.machine.state.outcome)
    }

    @Test
    fun `내가 기권하면 저장하지 않고 기권 쓰기를 보낸다`() {
        val h = Harness(host = true)
        h.startMatch()
        h.feed(h.machine.onLeave())
        assertEquals(1, h.count(Leave(forfeit = true)))
        assertEquals(1, h.count(StopExercise(saveRecord = false)))
        assertEquals(BattlePhase.LEFT, h.machine.state.phase)
        assertTrue(h.machine.isOver)
    }

    @Test
    fun `완주 뒤 기다리다 나가면 기권으로 쓰지 않는다`() {
        val h = Harness(host = true)
        h.startMatch()
        h.exercise(46, Grade.PERFECT, ExercisePhase.FINISHED)
        h.feed(h.machine.onLeave())
        assertEquals(1, h.count(Leave(forfeit = false)))
        assertEquals(0, h.log.count { it is StopExercise })
    }

    @Test
    fun `운동이 끝나고 10초 안에 다시 연결되지 않으면 결과를 확인할 수 없음`() {
        val h = Harness(host = true)
        h.startMatch()
        h.feed(h.machine.onServerConnected(false))
        h.advance(3_000L)
        h.exercise(46, Grade.PERFECT, ExercisePhase.FINISHED)
        h.advance(9_999L)
        assertEquals(BattlePhase.WAITING_RESULT, h.machine.state.phase)
        h.advance(1L)
        assertEquals(BattlePhase.UNCONFIRMED, h.machine.state.phase)
    }

    @Test
    fun `대기 중에 방이 사라지면 취소된다`() {
        val h = Harness(host = false)
        h.publish()
        h.feed(h.machine.onRoom(null))
        assertEquals(BattlePhase.CANCELLED, h.machine.state.phase)
        assertEquals(CancelReason.ROOM_CLOSED, h.machine.state.cancelReason)
    }

    @Test
    fun `대기 중에 손님이 나가면 방장 쪽은 취소된다`() {
        val h = Harness(host = true)
        h.publish()
        h.other = h.other.copy(connected = false)
        h.publish()
        assertEquals(CancelReason.OPPONENT_LEFT, h.machine.state.cancelReason)
    }

    @Test
    fun `백그라운드에서는 진행 값을 보내지 않고 돌아오면 다시 보낸다`() {
        val h = Harness(host = true)
        h.startMatch()
        h.feed(h.machine.onBackground(true))
        h.exercise(5)
        assertEquals(0, h.log.filterIsInstance<BattleCommand.SendProgress>().count { it.progress.beatIndex == 5 })
        h.feed(h.machine.onBackground(false))
        assertEquals(1, h.log.filterIsInstance<BattleCommand.SendProgress>().count { it.progress.beatIndex == 5 })
    }

    @Test
    fun `백그라운드에 5초 넘게 있어 상대가 기권을 쓰면 돌아온 쪽은 지고 기록을 저장하지 않는다`() {
        val h = Harness(host = false)
        h.startMatch()
        h.exercise(3, Grade.PERFECT)
        h.ackAll()
        h.feed(h.machine.onBackground(true))
        for (beat in 1..6) {
            h.other = h.other.copy(beatIndex = beat)
            h.publish()
            h.advance(1_000L)
        }
        // 상대 기기가 내 박자 번호가 멈춘 것을 보고 자기 finished와 status=finished를 함께 썼다.
        h.other = h.other.copy(finished = true, score = 9)
        h.status = RoomStatus.FINISHED
        h.publish()
        h.feed(h.machine.onBackground(false))
        assertEquals(MatchOutcome.LOSE, h.machine.state.outcome)
        assertEquals(1, h.count(StopExercise(saveRecord = false)))
        assertEquals(0, h.log.count { it is ClaimOpponentDropped })
    }

    private companion object {
        const val HOST = "host"
        const val GUEST = "guest"
    }
}
