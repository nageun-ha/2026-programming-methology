package com.example.prm_project.ui.userchart

import com.example.prm_project.chartgen.UserChart
import com.example.prm_project.chartgen.UserChartCodec
import com.example.prm_project.judge.userCharts
import com.example.prm_project.model.Chart
import com.example.prm_project.model.ChartItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class UserChartViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private var disk = listOf<UserChart>()
    private var failSave = false

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() {
        Dispatchers.resetMain()
        userCharts = emptyList()
    }

    @Test
    fun `이름을 바꾸면 공백을 다듬어 저장하고 빈 이름은 무시하며 저장에 실패하면 되돌린다`() = runTest(dispatcher) {
        userCharts = listOf(UserChart("my_aaaaaa", "처음", Chart(60, listOf(ChartItem.Pose("squat", 2))), emptyList(), "ABC234"))
        val vm = UserChartViewModel({ _, _, _ -> null }, { if (failSave) error("disk full") else disk = it }) { error("no share") }
        vm.rename("my_aaaaaa", "  " + "가".repeat(30) + "\n")
        vm.rename("my_aaaaaa", "  ")
        runCurrent()
        assertEquals("가".repeat(UserChartCodec.NAME_MAX), disk.single().name)
        assertEquals("ABC234", disk.single().shareCode) // 공유 코드는 그대로(공유 데이터는 안 바뀜)

        failSave = true
        vm.rename("my_aaaaaa", "저녁")
        runCurrent()
        assertEquals("가".repeat(UserChartCodec.NAME_MAX), userCharts.single().name)
        assertEquals("채보를 저장하지 못했어요", vm.message)
    }
}
