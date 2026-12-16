package com.example.prm_project.ui.routine

import com.example.prm_project.chartgen.UserChart
import com.example.prm_project.judge.userCharts
import com.example.prm_project.model.Chart
import com.example.prm_project.model.ChartItem
import com.example.prm_project.routine.ChartShare
import com.example.prm_project.routine.Routine
import com.example.prm_project.routine.RoutineShare
import com.example.prm_project.routine.ShareError
import com.example.prm_project.routine.ShareResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RoutineViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before fun setUp() {
        Dispatchers.setMain(dispatcher)
        userCharts = emptyList()
    }

    @After fun tearDown() {
        Dispatchers.resetMain()
        userCharts = emptyList()
    }

    private class TestShare : RoutineShare {
        var uploads = 0
        var download: ShareResult<Routine> = ShareResult.Failed(ShareError.NOT_FOUND)
        override suspend fun upload(routine: Routine): ShareResult<String> = ShareResult.Done("ABC234").also { uploads++ }
        override suspend fun download(code: String) = download
    }

    /** 채보 코드 → 채보. 올리면 "CHT" + 번호 코드를 준다. */
    private class TestChartShare : ChartShare {
        val remote = mutableMapOf<String, UserChart>()
        val uploaded = mutableListOf<String>()
        override suspend fun upload(chart: UserChart): ShareResult<String> {
            val code = "CHT${uploaded.size + 2}AA".take(6)
            uploaded += chart.id
            remote[code] = chart
            return ShareResult.Done(code)
        }
        override suspend fun download(code: String): ShareResult<UserChart> =
            remote[code]?.let { ShareResult.Done(it.copy(id = "my_got${code.lowercase().filter { c -> c.isLetter() }}", shareCode = code)) }
                ?: ShareResult.Failed(ShareError.NOT_FOUND)
    }

    private var disk = listOf<Routine>()
    private var chartDisk = listOf<UserChart>()
    private var failSave = false
    private val share = TestShare()
    private val chartShare = TestChartShare()

    private fun newViewModel() = RoutineViewModel(
        load = { disk },
        save = { if (failSave) error("disk full") else disk = it },
        shareFactory = { share },
        chartShareFactory = { chartShare },
        saveCharts = { chartDisk = it },
    )

    private fun chart(id: String, code: String? = null) =
        UserChart(id, "채보 $id", Chart(60, listOf(ChartItem.Rest(3), ChartItem.Pose("squat", 2))), emptyList(), code)

    /** 올린 루틴을 그대로 돌려주는 공유. */
    private class EchoShare : RoutineShare {
        var last: Routine? = null
        override suspend fun upload(routine: Routine): ShareResult<String> = ShareResult.Done("RTN234").also { last = routine }
        override suspend fun download(code: String): ShareResult<Routine> =
            last?.takeIf { code == "RTN234" }?.let { ShareResult.Done(it.copy(id = "", shareCode = code)) } ?: ShareResult.Failed(ShareError.NOT_FOUND)
    }

    @Test
    fun `루틴을 만들고 지우면 디스크에도 반영된다`() = runTest(dispatcher) {
        val vm = newViewModel()
        vm.add("  아침  ", listOf("demo", "lower_body", "demo", "tempo"))
        vm.add("빈 루틴", emptyList())
        runCurrent()
        assertEquals(listOf("아침"), disk.map { it.name })
        assertEquals(listOf("demo", "lower_body", "demo", "tempo"), disk.single().chartIds)

        vm.delete(disk.single().id)
        runCurrent()
        assertEquals(emptyList<Routine>(), disk)
    }

    @Test
    fun `저장에 실패하면 저장된 목록으로 되돌리고 알린다`() = runTest(dispatcher) {
        val vm = newViewModel()
        failSave = true
        vm.add("아침", listOf("demo"))
        runCurrent()
        assertEquals(emptyList<Routine>(), vm.routines)
        assertEquals("루틴을 저장하지 못했어요", vm.message)
    }

    @Test
    fun `처음 공유하면 코드를 저장하고 다시 공유하면 같은 코드를 쓴다`() = runTest(dispatcher) {
        val vm = newViewModel()
        vm.add("아침", listOf("demo"))
        runCurrent()
        vm.share(vm.routines.single())
        runCurrent()
        assertEquals("ABC234", vm.shared?.shareCode)
        assertEquals("ABC234", disk.single().shareCode)

        vm.shared = null
        vm.share(vm.routines.single())
        runCurrent()
        assertEquals(1, share.uploads)
        assertEquals("ABC234", vm.shared?.shareCode)
    }

    @Test
    fun `코드로 가져오면 내 루틴에 한 번만 추가한다`() = runTest(dispatcher) {
        val vm = newViewModel()
        share.download = ShareResult.Done(Routine("", "친구 루틴", listOf("tempo", "demo"), shareCode = "XYZ789"))
        var closed = 0
        repeat(2) {
            vm.import("xyz789") { closed++ }
            runCurrent()
        }
        assertEquals(2, closed)
        assertEquals(listOf("친구 루틴"), disk.map { it.name })
        assertFalse(disk.single().id.isEmpty())
        assertFalse(vm.busy)
    }

    @Test
    fun `없는 코드면 오류를 남기고 창을 닫지 않는다`() = runTest(dispatcher) {
        val vm = newViewModel()
        var closed = false
        vm.import("ABC234") { closed = true }
        runCurrent()
        assertFalse(closed)
        assertEquals(ShareError.NOT_FOUND.message, vm.message)
        vm.clearMessage()
        assertNull(vm.message)
    }

    @Test
    fun `루틴에 없는 코드면 내 채보로 받는다`() = runTest(dispatcher) {
        chartShare.remote["CHT234"] = chart("my_friend")
        val vm = newViewModel()
        var closed = false
        vm.import("CHT234") { closed = true }
        runCurrent()
        assertTrue(closed)
        assertEquals("'채보 my_friend' 채보를 가져왔어요", vm.message)
        assertEquals(listOf("CHT234"), userCharts.map { it.shareCode })
        assertEquals(userCharts, chartDisk)
        assertEquals(emptyList<Routine>(), disk)
    }

    @Test
    fun `이미 있는 채보나 루틴 코드를 다시 받으면 추가하지 않고 알린다`() = runTest(dispatcher) {
        chartShare.remote["CHT234"] = chart("my_friend")
        val vm = newViewModel()
        vm.import("CHT234") {}
        runCurrent()
        vm.import("CHT234") {}
        runCurrent()
        assertEquals("이미 있는 채보예요", vm.message)
        assertEquals(listOf("CHT234"), userCharts.map { it.shareCode })

        share.download = ShareResult.Done(Routine("", "친구 루틴", listOf("demo", "code:CHT234"), shareCode = "RTN234"))
        vm.import("RTN234") {}
        runCurrent()
        assertEquals("'친구 루틴' 루틴을 가져왔어요", vm.message)
        vm.import("RTN234") {}
        runCurrent()
        assertEquals("이미 있는 루틴이에요", vm.message)
        assertEquals(1, disk.size)
        assertEquals(listOf("CHT234"), userCharts.map { it.shareCode })
    }

    @Test
    fun `루틴에도 채보에도 없는 코드면 없는 코드라고 알린다`() = runTest(dispatcher) {
        val vm = newViewModel()
        vm.import("ZZZ234") {}
        runCurrent()
        assertEquals(ShareError.NOT_FOUND.message, vm.message)
        assertEquals(emptyList<UserChart>(), userCharts)
    }

    @Test
    fun `내 채보가 든 루틴은 채보를 먼저 공유하고 code 항목으로 올린다`() = runTest(dispatcher) {
        val echo = EchoShare()
        userCharts = listOf(chart("my_aaaaaa"), chart("my_bbbbbb", code = "OLD234"))
        val vm = RoutineViewModel({ disk }, { disk = it }, { echo }, { chartShare }, { chartDisk = it })
        vm.add("섞은 루틴", listOf("demo", "my_aaaaaa", "my_bbbbbb", "my_aaaaaa"))
        runCurrent()
        vm.share(vm.routines.single())
        runCurrent()

        assertEquals(listOf("my_aaaaaa"), chartShare.uploaded) // 코드가 없던 채보만 한 번 올린다
        val code = userCharts.first().shareCode!!
        assertEquals(listOf("demo", "code:$code", "code:OLD234", "code:$code"), echo.last!!.chartIds)
        assertEquals(listOf("demo", "my_aaaaaa", "my_bbbbbb", "my_aaaaaa"), disk.single().chartIds) // 내 기기 루틴은 그대로
        assertEquals("RTN234", disk.single().shareCode)
        assertEquals(code, chartDisk.first().shareCode)
    }

    @Test
    fun `내 채보가 든 루틴을 받으면 채보를 추가하고 이 기기 id로 바꾼다`() = runTest(dispatcher) {
        chartShare.remote["NEW234"] = chart("my_remote")
        userCharts = listOf(chart("my_mine00".take(9), code = "OLD234"))
        share.download = ShareResult.Done(Routine("", "친구 루틴", listOf("demo", "code:NEW234", "code:OLD234", "code:NEW234"), shareCode = "RTN234"))
        val vm = newViewModel()
        vm.import("RTN234") {}
        runCurrent()

        assertEquals("'친구 루틴' 루틴을 가져왔어요", vm.message)
        assertEquals(listOf("OLD234", "NEW234"), userCharts.map { it.shareCode }) // 이미 있던 채보는 다시 받지 않는다
        val newId = userCharts.last().id
        assertEquals(listOf("demo", newId, "my_mine00", newId), disk.single().chartIds)
        assertEquals(userCharts, chartDisk)
    }

    @Test
    fun `루틴 안의 채보를 하나라도 못 받으면 루틴을 저장하지 않는다`() = runTest(dispatcher) {
        chartShare.remote["NEW234"] = chart("my_remote")
        share.download = ShareResult.Done(Routine("", "친구 루틴", listOf("code:NEW234", "code:GONE23"), shareCode = "RTN234"))
        val vm = newViewModel()
        var closed = false
        vm.import("RTN234") { closed = true }
        runCurrent()

        assertFalse(closed)
        assertEquals(ShareError.NOT_FOUND.message, vm.message)
        assertEquals(emptyList<Routine>(), disk)
        assertEquals(emptyList<UserChart>(), userCharts)
        assertEquals(emptyList<UserChart>(), chartDisk)
    }

    @Test
    fun `이름을 바꾸면 공백을 다듬어 저장하고 빈 이름은 무시하며 저장에 실패하면 되돌린다`() = runTest(dispatcher) {
        val vm = newViewModel()
        vm.add("아침", listOf("demo"))
        runCurrent()
        val id = vm.routines.single().id
        vm.rename(id, "  " + "가".repeat(30) + "  ")
        vm.rename(id, "   ")
        runCurrent()
        assertEquals("가".repeat(Routine.NAME_MAX), disk.single().name)

        failSave = true
        vm.rename(id, "저녁")
        runCurrent()
        assertEquals("가".repeat(Routine.NAME_MAX), vm.routines.single().name)
        assertEquals("루틴을 저장하지 못했어요", vm.message)
    }
}
