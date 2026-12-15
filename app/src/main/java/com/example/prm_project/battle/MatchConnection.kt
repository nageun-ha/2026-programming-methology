package com.example.prm_project.battle

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** 방 진행 상태. waiting → playing → finished 순서로만 바뀐다. */
enum class RoomStatus { WAITING, PLAYING, FINISHED }

/** 한 참가자가 덮어써서 보내는 값. 영상은 보내지 않고, 관절 좌표는 [SharedPose]로 따로 보낸다. */
data class PlayerSnapshot(
    val ready: Boolean = false,
    val connected: Boolean = false,
    val finished: Boolean = false,
    val score: Int = 0,
    val combo: Int = 0,
    val beatIndex: Int = 0,
)

/**
 * 방 하나의 현재 값.
 *
 * @property chart 방장이 고른 채보([com.example.prm_project.judge.ChartPick.encode]). 없으면 기본 채보다.
 */
data class RoomSnapshot(
    val hostUid: String,
    val guestUid: String?,
    val status: RoomStatus,
    val players: Map<String, PlayerSnapshot>,
    val chart: String? = null,
)

/** 내가 보내는 진행 값. */
data class Progress(val score: Int, val combo: Int, val beatIndex: Int)

/**
 * 입장한 방 하나와의 통신. 화면, 점수 계산, 진행 규칙은 이 인터페이스만 보고 Firebase를 직접 참조하지 않는다.
 *
 * 쓰기 함수는 서버가 받아들였으면 true, 거부했으면 false를 돌려준다.
 * 연결이 끊긴 동안의 쓰기는 다시 연결될 때까지 끝나지 않을 수 있다.
 */
interface MatchConnection {
    val myUid: String
    val isHost: Boolean

    /** 방의 현재 값. 방이 지워졌으면 null이다. */
    val room: StateFlow<RoomSnapshot?>

    /** 내 기기가 서버에 연결돼 있는지(`.info/connected`). */
    val serverConnected: StateFlow<Boolean>

    /** 내 `ready=true`. */
    suspend fun sendReady(): Boolean

    /** 방장만: `status=playing`. 두 사람 모두 `ready`와 `connected`일 때만 받아들여진다. */
    suspend fun startPlaying(): Boolean

    /** 내 현재 총점·콤보·박자 번호를 덮어쓴다. */
    suspend fun sendProgress(progress: Progress): Boolean

    /** 완주: 최종 값과 `finished=true`를 한 번에 쓴다. */
    suspend fun finishRun(progress: Progress): Boolean

    /** 둘 다 끝났을 때 `status=finished`. 이미 finished면 거부된다. */
    suspend fun closeMatch(): Boolean

    /** 상대가 끊겼을 때: 내 값과 `finished=true`, `status=finished`를 한 번에 쓴다. */
    suspend fun claimOpponentDropped(progress: Progress): Boolean

    /**
     * 방에서 나간다. 재연결 처리를 먼저 끈다.
     * - 시작 전: 방장은 방을 지우고, 손님은 `connected=false`만 쓴다.
     * - 진행 중이고 [forfeit]이면 `connected=false`와 `status=finished`를 한 번에 쓴다(기권).
     * - 그 밖에는 `connected=false`만 쓴다.
     */
    suspend fun leave(forfeit: Boolean)

    /** 리스너를 모두 해제한다. */
    fun close()

    /** 상대 자세. 연결 구현이 자세를 주고받지 않으면 계속 [OpponentPose.Waiting]이다. */
    val opponentPose: StateFlow<OpponentPose> get() = NO_POSE

    /**
     * 내 자세를 덮어쓴다. null이면 자세 공유를 껐다고 알린다. 결과를 기다리지 않는다.
     * 보낸 자세는 [close]와 연결이 끊길 때 지운다.
     */
    fun sendPose(pose: SharedPose?) = Unit
}

private val NO_POSE: StateFlow<OpponentPose> = MutableStateFlow(OpponentPose.Waiting)

/** [BattleCommand.Write]를 연결에 맞는 쓰기로 바꿔 실행한다. */
suspend fun MatchConnection.execute(command: BattleCommand.Write): Boolean = when (command) {
    BattleCommand.SendReady -> sendReady()
    BattleCommand.StartPlaying -> startPlaying()
    is BattleCommand.SendProgress -> sendProgress(command.progress)
    is BattleCommand.FinishRun -> finishRun(command.progress)
    BattleCommand.CloseMatch -> closeMatch()
    is BattleCommand.ClaimOpponentDropped -> claimOpponentDropped(command.progress)
    is BattleCommand.Leave -> {
        leave(command.forfeit)
        true
    }
}
