package com.example.prm_project.ui.routine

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
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RoutineViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    private class TestShare : RoutineShare {
        var uploads = 0
        var download: ShareResult<Routine> = ShareResult.Failed(ShareError.NOT_FOUND)
        override suspend fun upload(routine: Routine): ShareResult<String> = ShareResult.Done("ABC234").also { uploads++ }
        override suspend fun download(code: String) = download
    }

    private var disk = listOf<Routine>()
    private var failSave = false
    private val share = TestShare()

    private fun newViewModel() = RoutineViewModel(
        load = { disk },
        save = { if (failSave) error("disk full") else disk = it },
        shareFactory = { share },
    )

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
}
