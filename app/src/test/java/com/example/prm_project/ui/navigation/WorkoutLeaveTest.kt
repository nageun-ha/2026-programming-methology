package com.example.prm_project.ui.navigation

import com.example.prm_project.data.ExerciseRecordDao
import com.example.prm_project.data.ExerciseRecordEntity
import com.example.prm_project.data.RecordRepository
import com.example.prm_project.model.ExerciseRecord
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** 운동에서 나간 뒤 늦게 도착한 완료 기록을 저장하지 않는지 확인한다. */
@OptIn(ExperimentalCoroutinesApi::class)
class WorkoutLeaveTest {
    private val dispatcher = StandardTestDispatcher()
    private val record = ExerciseRecord(LocalDate.of(2026, 12, 6), 10, 0, 0, 0)
    private val saved = mutableListOf<ExerciseRecordEntity>()
    private var fail = false
    private val repository = RecordRepository(object : ExerciseRecordDao {
        /** 실패 조건을 제어하고 성공한 삽입을 기록한다. */
        override suspend fun insert(record: ExerciseRecordEntity) {
            check(!fail)
            saved += record
        }

        /** 검증용 저장 목록을 반환한다. */
        override suspend fun recordsBetween(from: Long, to: Long) = saved.toList()
    })

    /** ViewModel의 메인 코루틴을 테스트 스케줄러에 연결한다. */
    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    /** 테스트 종료 후 메인 디스패처를 복구한다. */
    @After fun tearDown() = Dispatchers.resetMain()

    /** 나간 운동이 화면이 닫히는 동안 완료돼도 저장하지 않고, 다음 운동은 저장한다. */
    @Test fun lateFinishAfterLeaveIsIgnored() = runTest(dispatcher) {
        val state = WorkoutNavigationState()
        state.start("a", repository)
        assertTrue(state.leave("a"))

        state.start("a", repository)
        state.finish("a", record)
        runCurrent()
        assertTrue(saved.isEmpty())
        assertFalse(state.saving)
        assertFalse(state.saveFailed)

        state.start("b", repository)
        state.finish("b", record.copy(durationSec = 20))
        runCurrent()
        assertEquals(20, saved.single().durationSec)
    }

    /** 저장 중이거나 실패한 운동은 leave로 나갈 수 없다. */
    @Test fun leaveRejectedWhileSavingOrFailed() = runTest(dispatcher) {
        val state = WorkoutNavigationState()
        fail = true
        state.start("a", repository)
        state.finish("a", record)
        assertFalse(state.leave("a"))
        runCurrent()
        assertTrue(state.saveFailed)
        assertFalse(state.leave("a"))
    }

    /** 실패 기록을 버린 운동도 늦게 완료되면 다시 저장하지 않는다. */
    @Test fun lateFinishAfterDiscardIsIgnored() = runTest(dispatcher) {
        val state = WorkoutNavigationState()
        fail = true
        state.start("a", repository)
        state.finish("a", record)
        runCurrent()
        assertTrue(state.discardFailedRecord())

        fail = false
        state.start("a", repository)
        state.finish("a", record)
        runCurrent()
        assertTrue(saved.isEmpty())
        assertFalse(state.saveFailed)
    }
}
