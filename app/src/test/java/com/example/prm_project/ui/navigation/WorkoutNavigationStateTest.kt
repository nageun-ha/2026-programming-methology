package com.example.prm_project.ui.navigation

import com.example.prm_project.data.ExerciseRecordDao
import com.example.prm_project.data.ExerciseRecordEntity
import com.example.prm_project.data.RecordRepository
import com.example.prm_project.model.ExerciseRecord
import java.time.LocalDate
import kotlinx.coroutines.CompletableDeferred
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

/** 운동별 비동기 저장 및 재시도 상태를 검증한다. */
@OptIn(ExperimentalCoroutinesApi::class)
class WorkoutNavigationStateTest {
    private val dispatcher = StandardTestDispatcher()
    private val date = LocalDate.of(2026, 12, 4)
    private val first = ExerciseRecord(date, 10, 0, 0, 0)
    private val second = first.copy(durationSec = 20)
    private val state = WorkoutNavigationState()
    private val dao = ControlledDao()
    private val repository = RecordRepository(dao)

    /** ViewModel이 테스트용 메인 디스패처를 사용하도록 한다. */
    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    /** 다음 테스트를 위해 메인 디스패처를 복구한다. */
    @After
    fun tearDown() = Dispatchers.resetMain()

    /** 회전이나 이벤트 재전달로 같은 운동이 중복 저장되지 않는다. */
    @Test
    fun repeatedStartAndFinishSaveOnlyOnce() = runTest(dispatcher) {
        state.start("a", repository)
        state.finish("a", first)
        state.finish("a", first)
        runCurrent()
        state.start("a", repository)
        state.finish("a", first)
        runCurrent()

        assertEquals(first, state.result)
        assertEquals(listOf(first), repository.recordsBetween(date, date))
    }

    /** 이전 저장 완료가 현재 운동의 저장 상태를 바꾸지 않는다. */
    @Test
    fun previousSaveCannotPublishResultOrClearNewSavingState() = runTest(dispatcher) {
        val firstInsert = CompletableDeferred<Unit>()
        val secondInsert = CompletableDeferred<Unit>()
        dao.beforeInsert = { record ->
            if (record.durationSec == first.durationSec) firstInsert.await() else secondInsert.await()
        }
        state.start("a", repository)
        state.finish("a", first)
        runCurrent()
        state.start("b", repository)
        state.finish("a", first)
        state.finish("b", second)
        runCurrent()

        firstInsert.complete(Unit)
        runCurrent()
        assertTrue(state.saving)
        assertNull(state.result)

        secondInsert.complete(Unit)
        runCurrent()
        assertFalse(state.saving)
        assertEquals(second, state.result)
        assertEquals(listOf(first, second), repository.recordsBetween(date, date))
    }

    /** 초기화 전에 받은 완료 기록은 초기화된 뒤 저장한다. */
    @Test
    fun finishBeforeStartIsRetainedAndSavedOnInitialization() = runTest(dispatcher) {
        state.finish("a", first)
        state.retry()
        assertTrue(state.saveFailed)
        assertNull(state.result)

        state.start("a", repository)
        runCurrent()
        assertFalse(state.saveFailed)
        assertEquals(first, state.result)
        assertEquals(listOf(first), repository.recordsBetween(date, date))
    }

    /** 실패한 기록은 재시도로 한 번 저장한다. */
    @Test
    fun failedSaveCanBeRetried() = runTest(dispatcher) {
        dao.beforeInsert = { error("Test insert failure") }
        state.start("a", repository)
        state.finish("a", first)
        runCurrent()
        assertTrue(state.saveFailed)
        assertFalse(state.saving)
        assertNull(state.result)

        // 다른 운동을 시작해도 실패한 기록은 재시도할 수 있다.
        state.start("b", repository)
        state.finish("b", second)
        assertTrue(state.saveFailed)
        dao.beforeInsert = {}
        state.retry()
        runCurrent()
        assertFalse(state.saveFailed)
        assertEquals(first, state.result)
        assertEquals(listOf(first), repository.recordsBetween(date, date))
    }

    /** 각 저장을 테스트에서 지연하거나 실패시킬 수 있는 DAO다. */
    private class ControlledDao : ExerciseRecordDao {
        private val records = mutableListOf<ExerciseRecordEntity>()
        var beforeInsert: suspend (ExerciseRecordEntity) -> Unit = {}

        /** 지정한 동작이 성공한 경우에만 기록을 남긴다. */
        override suspend fun insert(record: ExerciseRecordEntity) {
            beforeInsert(record)
            records += record
        }

        /** 지정한 기간의 기록을 돌려준다. */
        override suspend fun recordsBetween(from: Long, to: Long): List<ExerciseRecordEntity> =
            records.filter { it.epochDay in from..to }
    }
}
