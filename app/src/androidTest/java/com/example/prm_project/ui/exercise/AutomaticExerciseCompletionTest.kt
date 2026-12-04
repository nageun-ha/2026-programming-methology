package com.example.prm_project.ui.exercise

import android.os.SystemClock

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.example.prm_project.data.RecordDatabase
import com.example.prm_project.data.RecordRepository
import com.example.prm_project.judge.RealExerciseSession
import com.example.prm_project.model.CalibrationConfig
import com.example.prm_project.model.Chart
import com.example.prm_project.model.ChartItem
import com.example.prm_project.model.DetectionState
import com.example.prm_project.model.Grade
import com.example.prm_project.model.PoseFrame
import com.example.prm_project.model.TargetPose
import com.example.prm_project.ui.result.ExerciseResultRecorder
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

/** 자동 종료가 지연된 판정까지 Room 기록에 포함하는지 확인한다. */
class AutomaticExerciseCompletionTest {
    /** 마감 데모의 기본 보정값에서 두 박자가 모두 저장된다. */
    @Test
    fun savesBothJudgmentsWithDefaultCalibration() = runBlocking {
        verifyAutomaticCompletion(bpm = 60, offsetMs = 0)
    }

    /** 최초 리뷰에서 지적한 지연 조건에서 마지막 박자를 보존한다. */
    @Test
    fun savesLastJudgmentWhenDelayExceedsOneBeat() = runBlocking {
        verifyAutomaticCompletion(bpm = 60, offsetMs = 1500)
    }

    /** 빠른 채보에서 지원 범위의 보정값으로도 마지막 박자를 보존한다. */
    @Test
    fun savesLastJudgmentWithSupportedDelayAtFasterTempo() = runBlocking {
        verifyAutomaticCompletion(bpm = 120, offsetMs = 750)
    }

    /** 실제 세션의 완료 이벤트를 저장하고 판독 횟수와 등급 합계를 다시 읽는다. */
    private suspend fun verifyAutomaticCompletion(bpm: Int, offsetMs: Long) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, RecordDatabase::class.java).build()
        val date = LocalDate.of(2026, 12, 3)
        try {
            val chart = Chart(bpm, listOf(ChartItem.Pose("a", 2)))
            val beatMs = 60_000L / chart.bpm
            var startedAtMs: Long? = null
            val frames = flow {
                if (offsetMs > 0) {
                    // 첫 박자는 프레임 없이 두고, 두 번째 박자는 보정값이 적용되어야 이 프레임을 고른다.
                    val frameTimeMs = checkNotNull(startedAtMs) + beatMs + offsetMs - 1
                    emit(PoseFrame(emptyMap(), 1, 1, frameTimeMs, DetectionState.USER_CAUSED_LOSS))
                }
            }
            val viewModel = withContext(Dispatchers.Main) {
                ExerciseViewModel(chart) { scope, exerciseChart ->
                    RealExerciseSession(
                        scope, frames, exerciseChart,
                        mapOf("a" to TargetPose("a", "A", emptyMap(), 10f)),
                        CalibrationConfig(poseLatencyOffsetMs = offsetMs),
                        clock = {
                            SystemClock.elapsedRealtime().also { if (startedAtMs == null) startedAtMs = it }
                        },
                        today = { date },
                    )
                }.also { it.start() }
            }
            val record = withTimeout(15_000) { viewModel.finished.first() }
            val repository = RecordRepository(database.exerciseRecordDao())
            ExerciseResultRecorder(repository).save(record)

            val persisted = repository.recordsBetween(date, date).single()
            val scenario = "BPM=$bpm; offsetMs=$offsetMs"
            assertEquals(scenario, 2, persisted.judgedCount)
            val expectedMisses = if (offsetMs > 0) 1 else 0
            assertEquals(scenario, 2 - expectedMisses, persisted.softwareFailCount)
            assertEquals(scenario, 2 - expectedMisses, persisted.successCount)
            assertEquals(scenario, 2 - expectedMisses, persisted.gradeCounts.getValue(Grade.GREAT))
            assertEquals(scenario, expectedMisses, persisted.gradeCounts.getValue(Grade.MISS))
            assertEquals(scenario, persisted.judgedCount, persisted.gradeCounts.values.sum())
            assertEquals(scenario, (chart.items.sumOf { it.beats } * beatMs / 1000).toInt(), persisted.durationSec)
            assertEquals(scenario, record, persisted)
        } finally {
            database.close()
        }
    }
}
