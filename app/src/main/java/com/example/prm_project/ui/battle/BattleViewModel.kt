package com.example.prm_project.ui.battle

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.prm_project.battle.BattleCommand
import com.example.prm_project.battle.BattleDriver
import com.example.prm_project.battle.BattlePhase
import com.example.prm_project.battle.FakeMatchConnection
import com.example.prm_project.battle.LobbyError
import com.example.prm_project.battle.LobbyResult
import com.example.prm_project.battle.MatchConnection
import com.example.prm_project.battle.MatchLobby
import com.example.prm_project.battle.RoomSnapshot
import com.example.prm_project.battle.SharedPose
import com.example.prm_project.judge.ChartPick
import com.example.prm_project.model.Chart
import com.example.prm_project.model.ExerciseState
import com.example.prm_project.model.Grade
import com.example.prm_project.model.PoseFrame
import com.example.prm_project.online.FirebaseLobby
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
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
    private val aiConnection: (CoroutineScope, Chart) -> MatchConnection = { scope, chart -> FakeMatchConnection(scope, chart) },
    lobbyFactory: () -> MatchLobby = { FirebaseLobby() },
) : ViewModel() {

    /** 진행 중인 대결 하나. */
    class Match(
        val workoutId: String,
        val connection: MatchConnection,
        val driver: BattleDriver,
        val isAi: Boolean,
        val useFakeExercise: Boolean,
        val gradeOrder: FakeGradeOrder,
        /** 이 대결에서 내 자세를 상대에게 보내는지. AI 대결은 보내지 않는다. */
        val sharePose: Boolean,
        /** 이 대결의 채보. 방장이 고른 채보이고, 두 사람이 같은 채보를 한다. */
        val chart: Chart,
    )

    /** 방장이 손님을 기다리는 방. */
    class Hosting(val name: String, val password: String, val connection: MatchConnection)

    private val lobby by lazy(lobbyFactory)

    var match by mutableStateOf<Match?>(null)
        private set

    var hosting by mutableStateOf<Hosting?>(null)
        private set

    /** 방 만들기·입장 중이면 true. */
    var lobbyBusy by mutableStateOf(false)
        private set

    /** 마지막 방 만들기·입장 오류. 화면이 입력을 바꾸면 지운다. */
    var lobbyError by mutableStateOf<LobbyError?>(null)

    /** 디버그 빌드에서 카메라 대신 가짜 운동을 쓸지. */
    var useFakeExercise by mutableStateOf(false)
    var fakeGradeOrder by mutableStateOf(FakeGradeOrder.DEFAULT)

    /** 온라인 대결에서 내 관절 위치를 상대에게 보낼지. 방 만들기·입장 화면의 스위치다. 앱을 끄기 전까지 유지된다. */
    var sharePose by mutableStateOf(true)

    /** AI 대결과 방 만들기에서 쓸 채보. 채보 선택 화면에서 고른다. 손님은 방에 저장된 채보를 쓴다. */
    var chartPick by mutableStateOf(ChartPick.DEFAULT)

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
    private var hostingJob: Job? = null
    private var lastRoom: Triple<String, String, ChartPick>? = null
    private var attachedPoses: Flow<PoseFrame>? = null
    private var poseJob: Job? = null
    private var lastPoseAt: Long? = null
    private var inBackground = false

    /** AI 상대와 새 대결을 시작하고 운동 ID를 돌려준다. */
    fun startAiMatch(): String = chartPick.let { startMatch(aiConnection(viewModelScope, it.chart()), isAi = true, it) }

    /** 이름과 비밀번호로 방을 만들고 손님을 기다린다. 손님이 연결되면 대결이 시작된다. */
    fun createRoom(name: String, password: String, chart: ChartPick = chartPick) = lobbyCall({ lobby.createRoom(name, password, chart) }) { connection ->
        lastRoom = Triple(name, password, chart)
        waitForGuest(Hosting(name, password, connection))
    }

    /** 이름과 비밀번호로 방에 들어가 대결을 시작한다. */
    fun joinRoom(name: String, password: String) = lobbyCall({ lobby.joinRoom(name, password) }) { connection ->
        startMatch(connection, isAi = false, ChartPick.decode(connection.room.value?.chart))
    }

    /** 손님을 기다리다 나간다. 방장은 방을 지운다. */
    fun cancelHosting() {
        val current = hosting ?: return
        hostingJob?.cancel()
        hosting = null
        viewModelScope.launch {
            current.connection.leave(forfeit = false)
            current.connection.close()
        }
    }

    /** 시작 전에 손님이 나갔다. 방을 지운 뒤 같은 이름과 비밀번호로 다시 만든다. */
    fun recreateRoom() {
        val old = match?.connection ?: return
        val (name, password, chart) = lastRoom ?: return
        endMatch()
        lobbyBusy = true
        viewModelScope.launch {
            old.leave(forfeit = false)
            lobbyBusy = false
            createRoom(name, password, chart)
        }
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

    /**
     * 카메라 자세 프레임을 이 ViewModel의 수집기 하나로 받아 상대에게 보낸다. 같은 흐름을 다시 붙이면 무시한다.
     *
     * 카운트다운부터 내 운동이 끝날 때까지 [POSE_INTERVAL_MS]마다 하나만 보낸다.
     * 자세 공유를 껐거나, 백그라운드이거나, 서버와 끊겨 있으면 보내지 않는다. 끊긴 동안의 쓰기가 쌓였다가 한꺼번에 가지 않게 하려는 것이다.
     */
    fun attachPoseFrames(frames: Flow<PoseFrame>) {
        if (attachedPoses === frames) return
        attachedPoses = frames
        poseJob?.cancel()
        poseJob = viewModelScope.launch { frames.collect(::sendPose) }
    }

    fun onBackground(inBackground: Boolean) {
        this.inBackground = inBackground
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
        poseJob?.cancel()
        poseJob = null
        attachedPoses = null
        lastPoseAt = null
    }

    override fun onCleared() {
        hosting?.connection?.close()
        match?.connection?.close()
    }

    private fun startMatch(connection: MatchConnection, isAi: Boolean, chart: ChartPick): String {
        endMatch()
        exerciseStartRequested = false
        stopRequest = null
        recordHandled = false
        val workoutId = UUID.randomUUID().toString()
        val driver = BattleDriver(viewModelScope, connection, clock, ::onExerciseCommand)
        val share = !isAi && sharePose
        match = Match(workoutId, connection, driver, isAi, useFakeExercise, fakeGradeOrder, share, chart.chart())
        if (!isAi && !share) connection.sendPose(null)
        return workoutId
    }

    private fun sendPose(frame: PoseFrame) {
        val current = match ?: return
        if (!current.sharePose || inBackground || !current.connection.serverConnected.value) return
        if (current.driver.state.value.phase !in POSE_PHASES) return
        val now = clock()
        lastPoseAt?.let { if (now - it < POSE_INTERVAL_MS) return }
        lastPoseAt = now
        current.connection.sendPose(SharedPose.from(frame))
    }

    private fun waitForGuest(room: Hosting) {
        hosting = room
        hostingJob = viewModelScope.launch {
            val snapshot = room.connection.room.first { it == null || it.guestConnected() }
            hosting = null
            if (snapshot == null) {
                room.connection.close()
                lobbyError = LobbyError.ROOM_CLOSED
            } else {
                startMatch(room.connection, isAi = false, ChartPick.decode(snapshot.chart))
            }
        }
    }

    private fun lobbyCall(request: suspend () -> LobbyResult, onJoined: (MatchConnection) -> Unit) {
        if (lobbyBusy || hosting != null) return
        lobbyBusy = true
        lobbyError = null
        viewModelScope.launch {
            when (val result = request()) {
                is LobbyResult.Joined -> onJoined(result.connection)
                is LobbyResult.Failed -> lobbyError = result.error
            }
            lobbyBusy = false
        }
    }

    private fun RoomSnapshot.guestConnected(): Boolean = guestUid?.let { players[it]?.connected } == true

    private fun onExerciseCommand(command: BattleCommand) {
        when (command) {
            BattleCommand.StartExercise -> exerciseStartRequested = true
            is BattleCommand.StopExercise -> if (stopRequest == null) stopRequest = command.saveRecord
            else -> Unit
        }
    }

    private companion object {
        /** 자세를 보내는 간격. 초당 10번이면 화면에서 움직임이 끊겨 보이지 않고 데이터는 초당 약 1KB다. */
        const val POSE_INTERVAL_MS = 100L

        /** 자세를 보내는 단계. 카운트다운부터 내 운동이 끝날 때까지다. */
        val POSE_PHASES = setOf(BattlePhase.COUNTDOWN, BattlePhase.WAITING_START, BattlePhase.PLAYING)
    }
}
