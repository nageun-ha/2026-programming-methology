package com.example.prm_project.ui.battle

import com.example.prm_project.battle.LobbyError
import com.example.prm_project.battle.LobbyResult
import com.example.prm_project.battle.MatchConnection
import com.example.prm_project.battle.MatchLobby
import com.example.prm_project.battle.PlayerSnapshot
import com.example.prm_project.battle.Progress
import com.example.prm_project.battle.RoomSnapshot
import com.example.prm_project.battle.RoomStatus
import com.example.prm_project.judge.ChartPick
import com.example.prm_project.judge.DEMO_CHART
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BattleLobbyViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    /** 방 값을 테스트가 바꾸는 연결. 쓰기는 모두 받아들인다. */
    private class TestConnection(override val myUid: String, override val isHost: Boolean) : MatchConnection {
        override val room = MutableStateFlow<RoomSnapshot?>(
            RoomSnapshot("host", null, RoomStatus.WAITING, mapOf("host" to PlayerSnapshot(connected = true))),
        )
        override val serverConnected = MutableStateFlow(true)
        val leaves = mutableListOf<Boolean>()
        var closed = false
        override suspend fun sendReady() = true
        override suspend fun startPlaying() = true
        override suspend fun sendProgress(progress: Progress) = true
        override suspend fun finishRun(progress: Progress) = true
        override suspend fun closeMatch() = true
        override suspend fun claimOpponentDropped(progress: Progress) = true
        override suspend fun leave(forfeit: Boolean) {
            leaves += forfeit
        }
        override fun close() {
            closed = true
        }
    }

    private class TestLobby(var result: () -> LobbyResult) : MatchLobby {
        val calls = mutableListOf<Pair<String, String>>()
        override suspend fun createRoom(name: String, password: String, chart: ChartPick) = result().also { calls += name to password }
        override suspend fun joinRoom(name: String, password: String) = result().also { calls += name to password }
    }

    private fun newViewModel(lobby: MatchLobby) = BattleViewModel(clock = { 0L }, lobbyFactory = { lobby })

    @Test
    fun `방을 만들면 손님이 연결될 때까지 기다렸다가 대결을 시작한다`() = runTest(dispatcher) {
        val connection = TestConnection("host", isHost = true)
        val vm = newViewModel(TestLobby { LobbyResult.Joined(connection) })
        vm.createRoom("우리반", "1234")
        runCurrent()
        assertEquals("우리반", vm.hosting?.name)
        assertNull(vm.match)

        connection.room.value = connection.room.value!!.copy(
            guestUid = "guest",
            players = connection.room.value!!.players + ("guest" to PlayerSnapshot()),
        )
        runCurrent()
        assertNull(vm.match)

        connection.room.value = connection.room.value!!.copy(
            players = connection.room.value!!.players + ("guest" to PlayerSnapshot(connected = true)),
        )
        runCurrent()
        assertNull(vm.hosting)
        assertNotNull(vm.match)
        assertFalse(vm.match!!.isAi)
        assertEquals(DEMO_CHART, vm.match!!.chart)
        vm.endMatch()
    }

    @Test
    fun `방 만들기에 실패하면 한국어 오류를 남기고 기다리지 않는다`() = runTest(dispatcher) {
        val vm = newViewModel(TestLobby { LobbyResult.Failed(LobbyError.NAME_TAKEN) })
        vm.createRoom("우리반", "1234")
        assertTrue(vm.lobbyBusy)
        runCurrent()
        assertFalse(vm.lobbyBusy)
        assertEquals(LobbyError.NAME_TAKEN, vm.lobbyError)
        assertEquals("이미 있는 방 이름이에요. 다른 이름을 써 주세요.", vm.lobbyError?.message)
        assertNull(vm.hosting)
    }

    @Test
    fun `기다리던 방이 사라지면 방이 닫혔다고 안내한다`() = runTest(dispatcher) {
        val connection = TestConnection("host", isHost = true)
        val vm = newViewModel(TestLobby { LobbyResult.Joined(connection) })
        vm.createRoom("우리반", "1234")
        runCurrent()
        connection.room.value = null
        runCurrent()
        assertNull(vm.hosting)
        assertEquals(LobbyError.ROOM_CLOSED, vm.lobbyError)
        assertTrue(connection.closed)
    }

    @Test
    fun `기다리다 나가면 방을 지우고 리스너를 해제한다`() = runTest(dispatcher) {
        val connection = TestConnection("host", isHost = true)
        val vm = newViewModel(TestLobby { LobbyResult.Joined(connection) })
        vm.createRoom("우리반", "1234")
        runCurrent()
        vm.cancelHosting()
        runCurrent()
        assertNull(vm.hosting)
        assertEquals(listOf(false), connection.leaves)
        assertTrue(connection.closed)
    }

    @Test
    fun `입장에 성공하면 바로 대결을 시작한다`() = runTest(dispatcher) {
        val connection = TestConnection("guest", isHost = false)
        val vm = newViewModel(TestLobby { LobbyResult.Joined(connection) })
        vm.joinRoom("우리반", "1234")
        runCurrent()
        assertNotNull(vm.match)
        assertFalse(vm.match!!.isAi)
        assertEquals(DEMO_CHART, vm.match!!.chart)
        vm.endMatch()
    }

    @Test
    fun `시작 전에 손님이 나가면 방을 지우고 같은 이름과 비밀번호로 다시 만든다`() = runTest(dispatcher) {
        val first = TestConnection("host", isHost = true)
        val second = TestConnection("host", isHost = true)
        val lobby = TestLobby { LobbyResult.Joined(first) }
        val vm = newViewModel(lobby)
        vm.createRoom("우리반", "1234")
        runCurrent()
        first.room.value = first.room.value!!.copy(
            guestUid = "guest",
            players = first.room.value!!.players + ("guest" to PlayerSnapshot(connected = true)),
        )
        runCurrent()
        assertNotNull(vm.match)

        lobby.result = { LobbyResult.Joined(second) }
        vm.recreateRoom()
        runCurrent()
        // 시작 전이라 기권 없이 나가며, 방장은 방을 지운다.
        assertTrue(first.leaves.isNotEmpty() && first.leaves.none { it })
        assertEquals(listOf("우리반" to "1234", "우리반" to "1234"), lobby.calls)
        assertEquals("우리반", vm.hosting?.name)
        assertNull(vm.match)
        vm.cancelHosting()
        runCurrent()
    }

    @Test
    fun `방에 들어가면 방장이 고른 채보로 대결한다`() = runTest(dispatcher) {
        val connection = TestConnection("guest", isHost = false)
        val pick = ChartPick("shuffle", 99L)
        connection.room.value = connection.room.value!!.copy(chart = pick.encode())
        val vm = newViewModel(TestLobby { LobbyResult.Joined(connection) })
        vm.joinRoom("우리반", "1234")
        runCurrent()
        assertEquals(pick.chart(), vm.match!!.chart)
        vm.endMatch()
    }
}
