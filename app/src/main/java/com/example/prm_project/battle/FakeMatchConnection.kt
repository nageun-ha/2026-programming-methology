package com.example.prm_project.battle

import com.example.prm_project.judge.DEMO_CHART
import com.example.prm_project.judge.TARGET_POSES
import com.example.prm_project.judge.buildGuidePose
import com.example.prm_project.model.Chart
import com.example.prm_project.model.ChartItem
import com.example.prm_project.model.Grade
import com.example.prm_project.model.JudgeResult
import com.example.prm_project.pose.FakePoseSource
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 인터넷 없이 AI 상대와 대결하는 연결. 나는 방장이고 AI는 입장해 준비를 마친 손님이다.
 *
 * 쓰기는 보안 규칙과 같은 조건으로 받아들이거나 거부한다. 상태는 되돌릴 수 없고, finished 뒤에는 players를 쓸 수 없다.
 *
 * @param aiGrade 박자 번호를 받아 AI의 등급을 돌려준다.
 * @param aiStallAtBeat 이 박자에서 AI가 연결된 채로 멈춘다(끊김 재현).
 * @param aiLeaveAtBeat 이 박자에서 AI가 기권한다.
 */
class FakeMatchConnection(
    private val scope: CoroutineScope,
    private val chart: Chart = DEMO_CHART,
    private val aiGrade: (Int) -> Grade = randomGrades(),
    private val aiStallAtBeat: Int? = null,
    private val aiLeaveAtBeat: Int? = null,
) : MatchConnection {
    override val myUid = ME
    override val isHost = true

    private val _room = MutableStateFlow<RoomSnapshot?>(
        RoomSnapshot(
            hostUid = ME,
            guestUid = AI,
            status = RoomStatus.WAITING,
            players = mapOf(ME to PlayerSnapshot(connected = true), AI to PlayerSnapshot(ready = true, connected = true)),
        ),
    )
    override val room: StateFlow<RoomSnapshot?> = _room.asStateFlow()
    override val serverConnected: StateFlow<Boolean> = MutableStateFlow(true).asStateFlow()

    private var aiJob: Job? = null

    // AI 자세 창에는 박자마다 그 박자의 목표 자세를 표준 체형으로 그린다. 휴식 박자는 서 있는 자세다.
    private val beatPoses: List<SharedPose> = aiBeatPoses(chart)
    private val _opponentPose = MutableStateFlow<OpponentPose>(OpponentPose.Shown(standingPose(), 0))
    override val opponentPose: StateFlow<OpponentPose> = _opponentPose.asStateFlow()

    override suspend fun sendReady() = updatePlayer(ME) { it.copy(ready = true) }

    override suspend fun startPlaying(): Boolean {
        val room = _room.value ?: return false
        val ready = room.players.values.all { it.ready && it.connected }
        if (room.status != RoomStatus.WAITING || !ready) return false
        _room.value = room.copy(status = RoomStatus.PLAYING)
        aiJob = scope.launch { playAi() }
        return true
    }

    override suspend fun sendProgress(progress: Progress) = updatePlayer(ME) { it.with(progress) }

    override suspend fun finishRun(progress: Progress): Boolean =
        updatePlayer(ME) { it.with(progress).copy(finished = true) }

    override suspend fun closeMatch(): Boolean {
        val room = _room.value ?: return false
        if (room.status != RoomStatus.PLAYING || !room.players.values.all { it.finished }) return false
        _room.value = room.copy(status = RoomStatus.FINISHED)
        return true
    }

    override suspend fun claimOpponentDropped(progress: Progress): Boolean {
        val room = _room.value ?: return false
        if (room.status != RoomStatus.PLAYING) return false
        val me = room.players.getValue(ME).with(progress).copy(finished = true)
        _room.value = room.copy(status = RoomStatus.FINISHED, players = room.players + (ME to me))
        return true
    }

    override suspend fun leave(forfeit: Boolean) {
        aiJob?.cancel()
        val room = _room.value ?: return
        when {
            room.status == RoomStatus.WAITING -> _room.value = null
            room.status == RoomStatus.PLAYING && forfeit -> _room.value = room.copy(
                status = RoomStatus.FINISHED,
                players = room.players + (ME to room.players.getValue(ME).copy(connected = false)),
            )
            else -> updatePlayer(ME) { it.copy(connected = false) }
        }
    }

    override fun close() {
        aiJob?.cancel()
    }

    private suspend fun playAi() {
        val beatMs = 60_000L / chart.bpm
        val poseBeats = chart.items.flatMap { item -> List(item.beats) { item is ChartItem.Pose } }
        val score = BattleScore()
        for ((beat, isPose) in poseBeats.withIndex()) {
            if (beat > 0) delay(beatMs)
            if (beat == aiStallAtBeat) return
            if (beat == aiLeaveAtBeat) {
                forfeitAi()
                return
            }
            if (isPose) score.apply(JudgeResult("ai", aiGrade(beat), false, beat, beat * beatMs))
            updatePlayer(AI) { it.with(Progress(score.score, score.combo, beat)) }
            _opponentPose.value = OpponentPose.Shown(beatPoses[beat], beat + 1)
        }
        delay(beatMs)
        updatePlayer(AI) { it.with(Progress(score.score, score.combo, poseBeats.size)).copy(finished = true) }
        closeMatch()
    }

    private fun forfeitAi() = _room.update { room ->
        if (room == null || room.status != RoomStatus.PLAYING) return@update room
        room.copy(
            status = RoomStatus.FINISHED,
            players = room.players + (AI to room.players.getValue(AI).copy(connected = false)),
        )
    }

    private fun updatePlayer(uid: String, change: (PlayerSnapshot) -> PlayerSnapshot): Boolean {
        val room = _room.value ?: return false
        if (room.status == RoomStatus.FINISHED) return false
        val player = room.players[uid] ?: return false
        _room.value = room.copy(players = room.players + (uid to change(player)))
        return true
    }

    private fun PlayerSnapshot.with(progress: Progress) =
        copy(score = progress.score, combo = progress.combo, beatIndex = progress.beatIndex)

    companion object {
        const val ME = "me"
        const val AI = "ai"

        private fun standingFrame() = FakePoseSource().frameAt(0)

        private fun standingPose() = SharedPose.from(standingFrame())

        /** 박자마다 AI가 보여 줄 자세. 목표 자세의 뼈 방향을 서 있는 가짜 체형에 맞춘다. */
        private fun aiBeatPoses(chart: Chart): List<SharedPose> {
            val standing = standingFrame()
            val targets = TARGET_POSES.associateBy { it.id }
            return chart.items.flatMap { item ->
                val pose = (item as? ChartItem.Pose)?.let { targets[it.poseId] }
                    ?.let { buildGuidePose(it.boneDirections, standing) }
                    ?.let { SharedPose.from(it, standing.imageWidth, standing.imageHeight) }
                List(item.beats) { pose ?: SharedPose.from(standing) }
            }
        }

        /** 박자마다 같은 결과가 나오는 무작위 등급. PERFECT 50%, GREAT 30%, BAD 15%, MISS 5%. */
        fun randomGrades(seed: Long = 7L): (Int) -> Grade = { beat ->
            val roll = Random(seed * 31 + beat).nextInt(100)
            when {
                roll < 50 -> Grade.PERFECT
                roll < 80 -> Grade.GREAT
                roll < 95 -> Grade.BAD
                else -> Grade.MISS
            }
        }
    }
}
