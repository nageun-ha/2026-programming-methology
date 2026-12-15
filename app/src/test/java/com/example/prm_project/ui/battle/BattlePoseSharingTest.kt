package com.example.prm_project.ui.battle

import com.example.prm_project.battle.LobbyResult
import com.example.prm_project.battle.MatchConnection
import com.example.prm_project.battle.MatchLobby
import com.example.prm_project.battle.PlayerSnapshot
import com.example.prm_project.battle.Progress
import com.example.prm_project.battle.RoomSnapshot
import com.example.prm_project.battle.RoomStatus
import com.example.prm_project.battle.SharedPose
import com.example.prm_project.judge.ChartPick
import com.example.prm_project.model.DetectionState
import com.example.prm_project.model.Joint
import com.example.prm_project.model.Landmark
import com.example.prm_project.model.PoseFrame
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BattlePoseSharingTest {
    private val dispatcher = StandardTestDispatcher()
    private var now = 0L

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    /** 보낸 자세를 기록하는 연결. 손님으로 입장한 상태다. */
    private class PoseConnection : MatchConnection {
        override val myUid = "guest"
        override val isHost = false
        override val room = MutableStateFlow<RoomSnapshot?>(
            RoomSnapshot(
                "host", "guest", RoomStatus.WAITING,
                mapOf("host" to PlayerSnapshot(connected = true), "guest" to PlayerSnapshot(connected = true)),
            ),
        )
        override val serverConnected = MutableStateFlow(true)
        val sent = mutableListOf<SharedPose?>()
        override suspend fun sendReady() = true
        override suspend fun startPlaying() = true
        override suspend fun sendProgress(progress: Progress) = true
        override suspend fun finishRun(progress: Progress) = true
        override suspend fun closeMatch() = true
        override suspend fun claimOpponentDropped(progress: Progress) = true
        override suspend fun leave(forfeit: Boolean) = Unit
        override fun close() = Unit
        override fun sendPose(pose: SharedPose?) {
            sent += pose
        }
    }

    private class Joined(val connection: MatchConnection) : MatchLobby {
        override suspend fun createRoom(name: String, password: String, chart: ChartPick) = LobbyResult.Joined(connection)
        override suspend fun joinRoom(name: String, password: String) = LobbyResult.Joined(connection)
    }

    private val frames = MutableSharedFlow<PoseFrame>(extraBufferCapacity = 16)
    private val frame = PoseFrame(mapOf(Joint.NOSE to Landmark(0.5f, 0.2f, 0.9f)), 480, 640, 0L, DetectionState.DETECTED)

    private fun TestScope.joined(sharePose: Boolean = true): Pair<BattleViewModel, PoseConnection> {
        val connection = PoseConnection()
        val vm = BattleViewModel(clock = { now }, lobbyFactory = { Joined(connection) })
        vm.sharePose = sharePose
        vm.joinRoom("우리반", "1234")
        runCurrent()
        vm.attachPoseFrames(frames)
        runCurrent()
        return vm to connection
    }

    private fun TestScope.emitAt(ms: Long) {
        now = ms
        frames.tryEmit(frame)
        runCurrent()
    }

    @Test
    fun `자세는 0점1초에 하나만 보낸다`() = runTest(dispatcher) {
        val (vm, connection) = joined()
        emitAt(0L)
        emitAt(50L)
        emitAt(99L)
        emitAt(100L)
        emitAt(150L)
        emitAt(230L)
        assertEquals(3, connection.sent.size)
        assertEquals(SharedPose.from(frame), connection.sent.first())
        vm.endMatch()
    }

    @Test
    fun `자세 공유를 끄면 공유 안 함을 한 번 알리고 자세는 보내지 않는다`() = runTest(dispatcher) {
        val (vm, connection) = joined(sharePose = false)
        emitAt(0L)
        emitAt(500L)
        assertEquals(1, connection.sent.size)
        assertNull(connection.sent.single())
        vm.endMatch()
    }

    @Test
    fun `백그라운드이거나 서버와 끊겨 있으면 보내지 않는다`() = runTest(dispatcher) {
        val (vm, connection) = joined()
        vm.onBackground(true)
        emitAt(0L)
        vm.onBackground(false)
        connection.serverConnected.value = false
        runCurrent()
        emitAt(200L)
        assertEquals(0, connection.sent.size)
        connection.serverConnected.value = true
        runCurrent()
        emitAt(400L)
        assertEquals(1, connection.sent.size)
        vm.endMatch()
    }

    @Test
    fun `대결을 나가면 더는 보내지 않는다`() = runTest(dispatcher) {
        val (vm, connection) = joined()
        emitAt(0L)
        vm.leave()
        runCurrent()
        emitAt(500L)
        assertEquals(1, connection.sent.size)
        vm.endMatch()
    }
}
