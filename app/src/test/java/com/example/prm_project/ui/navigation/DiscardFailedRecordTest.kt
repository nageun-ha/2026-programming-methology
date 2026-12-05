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

/** 실패 기록만 버릴 수 있고 다음 운동이 정상 저장되는지 확인한다. */
@OptIn(ExperimentalCoroutinesApi::class)
class DiscardFailedRecordTest {
    private val dispatcher = StandardTestDispatcher()

    /** ViewModel의 메인 코루틴을 테스트 스케줄러에 연결한다. */
    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    /** 테스트 종료 후 메인 디스패처를 복구한다. */
    @After fun tearDown() = Dispatchers.resetMain()

    /** 진행 중인 기록은 보존하며, 실패 기록만 지운 뒤 다음 운동을 저장한다. */
    @Test fun discardsOnlyFailedSaveAndAllowsNewWorkout() = runTest(dispatcher) {
        val state = WorkoutNavigationState()
        val date = LocalDate.of(2026, 12, 5)
        val record = ExerciseRecord(date, 10, 0, 0, 0)
        val saved = mutableListOf<ExerciseRecordEntity>()
        var fail = true
        val repository = RecordRepository(object : ExerciseRecordDao {
            /** 실패 조건을 제어하고 성공한 삽입을 기록한다. */
            override suspend fun insert(record: ExerciseRecordEntity) {
                check(!fail)
                saved += record
            }

            /** 검증용 저장 목록을 반환한다. */
            override suspend fun recordsBetween(from: Long, to: Long) = saved.toList()
        })

        assertFalse(state.discardFailedRecord())
        state.start("a", repository)
        state.finish("a", record)
        assertTrue(state.saving)
        assertFalse(state.discardFailedRecord())
        runCurrent()
        assertTrue(state.saveFailed)
        assertTrue(state.discardFailedRecord())
        assertFalse(state.saveFailed)
        assertFalse(state.discardFailedRecord())
        assertNull(state.result)

        fail = false
        state.retry()
        runCurrent()
        assertTrue(saved.isEmpty())
        state.start("b", repository)
        state.finish("b", record.copy(durationSec = 20))
        runCurrent()
        assertEquals(20, saved.single().durationSec)
    }
}
