package com.example.prm_project.ui.navigation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.example.prm_project.clip.LatestClip
import com.example.prm_project.data.RecordRepository
import com.example.prm_project.model.ExerciseRecord
import com.example.prm_project.model.Grade
import com.example.prm_project.ui.result.ExerciseResultRecorder
import java.util.logging.Level
import java.time.LocalDate
import java.util.logging.Logger
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.launch

/** 운동 종료 기록의 저장과 결과 화면 상태를 구성 변경 동안 유지한다. */
class WorkoutNavigationState(private val savedState: SavedStateHandle = SavedStateHandle()) : ViewModel() {
    // 추후 개선: 현재 result 는 프로세스 종료 때 저장되지 않아, 루틴 중 결과 화면에서 앱이 복원되면 home 으로 가며 루틴이 끊긴다(기록은 이미 저장됨).
    //   계획: 결과 레코드 id 를 savedState 에 남기고 복원 시 저장소에서 다시 읽는다.
    var result by mutableStateOf<ExerciseRecord?>(null)
        private set
    var saveFailed by mutableStateOf(false)
        private set
    private var activeWorkout: Workout? = null
    private var pending: Pair<String, ExerciseRecord>? = null
    private val left = mutableSetOf<String>()
    var saving by mutableStateOf(false)
        private set

    /**
     * 새 운동을 시작하는 화면 이동에서 호출한다. 운동 ID는 시작 시 한 번 생성하고
     * 화면 재구성 및 회전 후에도 같은 ID를 전달한다. 상태 변경은 메인 스레드에서 호출한다.
     */
    fun start(workoutId: String, repository: RecordRepository) {
        if (activeWorkout?.id == workoutId || workoutId in left) return
        // 재시도 가능한 실패 기록은 성공하기 전까지 다른 운동으로 덮지 않는다.
        if (saveFailed && pending?.first != workoutId) return
        activeWorkout = Workout(workoutId, ExerciseResultRecorder(repository))
        result = null
        LatestClip.reset() // 이번 운동 클립만 결과 화면에 보인다
        val failed = savedState.get<LongArray>("failedRecord:$workoutId")
        if (failed != null) {
            pending = workoutId to ExerciseRecord(
                date = LocalDate.ofEpochDay(failed[0]),
                durationSec = failed[1].toInt(),
                judgedCount = failed[2].toInt(),
                successCount = failed[3].toInt(),
                softwareFailCount = failed[4].toInt(),
                gradeCounts = Grade.entries.mapNotNull { grade ->
                    failed[5 + grade.ordinal].takeIf { it >= 0 }?.let { grade to it.toInt() }
                }.toMap(),
            )
            saveFailed = true
            return
        }
        pending = pending?.takeIf { it.first == workoutId }
        saveFailed = false
        saving = false
        retry()
    }

    /** 완료 기록을 저장한 뒤 결과 화면에 전달한다. */
    fun finish(workoutId: String, record: ExerciseRecord) {
        val workout = activeWorkout
        if ((workout != null && workout.id != workoutId) || workoutId in left) return
        if (saving || result != null || pending != null) return
        pending = workoutId to record
        if (workout == null) {
            saveFailed = true
            logger.warning("Workout finished before save initialization")
            return
        }
        save(workout, record)
    }

    /** 진행 중인 저장은 마치되 결과는 현재 운동에만 반영한다. */
    private fun save(workout: Workout, record: ExerciseRecord) {
        saving = true
        saveFailed = false
        viewModelScope.launch {
            try {
                savedState.remove<LongArray>("failedRecord:${workout.id}")
                workout.recorder.save(record)
                if (activeWorkout === workout) {
                    pending = null
                    result = record
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                logger.log(Level.SEVERE, "Exercise record save failed", error)
                if (activeWorkout === workout) {
                    savedState["failedRecord:${workout.id}"] = longArrayOf(
                        record.date.toEpochDay(), record.durationSec.toLong(),
                        record.judgedCount.toLong(), record.successCount.toLong(), record.softwareFailCount.toLong(),
                    ) + Grade.entries.map { (record.gradeCounts[it] ?: -1).toLong() }.toLongArray()
                    saveFailed = true
                }
            } finally {
                if (activeWorkout === workout) saving = false
            }
        }
    }

    /** 실패한 기록을 같은 저장 객체로 다시 시도한다. */
    fun retry() {
        val workout = activeWorkout ?: return
        val (workoutId, record) = pending ?: return
        if (workout.id == workoutId && !saving) save(workout, record)
    }

    /** 실패 기록을 복원 대상에서도 제거하고 실제로 비운 경우에만 true를 반환한다. */
    fun discardFailedRecord(): Boolean {
        if (!saveFailed || saving) return false
        pending?.first?.let {
            savedState.remove<LongArray>("failedRecord:$it")
            left += it
        }
        pending = null
        activeWorkout = null
        saveFailed = false
        return true
    }

    /**
     * 저장 전인 운동에서 나간다. 나간 운동 ID는 화면이 닫히는 동안 늦게 완료돼도 저장하지 않는다.
     * 저장 중이거나 실패했거나 이미 저장됐으면 false를 반환한다.
     */
    fun leave(workoutId: String): Boolean {
        if (saving || saveFailed || result != null) return false
        if (activeWorkout?.id == workoutId) activeWorkout = null
        left += workoutId
        return true
    }

    /** 저장 중인 코루틴이 참조하는 운동별 저장 상태다. */
    private class Workout(val id: String, val recorder: ExerciseResultRecorder)

    private companion object {
        val logger: Logger = Logger.getLogger(WorkoutNavigationState::class.java.name)
    }
}
