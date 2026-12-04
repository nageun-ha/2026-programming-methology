package com.example.prm_project.ui.navigation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.prm_project.data.RecordRepository
import com.example.prm_project.model.ExerciseRecord
import com.example.prm_project.ui.result.ExerciseResultRecorder
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.launch

/** 운동 종료 기록의 저장과 결과 화면 상태를 구성 변경 동안 유지한다. */
class WorkoutNavigationState : ViewModel() {
    var result by mutableStateOf<ExerciseRecord?>(null)
        private set
    var saveFailed by mutableStateOf(false)
        private set
    private var recorder: ExerciseResultRecorder? = null
    private var pending: ExerciseRecord? = null
    var saving by mutableStateOf(false)
        private set

    /** 새 운동에는 새 저장 객체를 사용한다. */
    fun start(repository: RecordRepository) {
        recorder = ExerciseResultRecorder(repository)
        result = null
        pending = null
        saveFailed = false
    }

    /** 완료 기록을 저장한 뒤 결과 화면에 전달한다. */
    fun finish(record: ExerciseRecord) {
        val currentRecorder = recorder ?: return
        if (saving || result != null) return
        pending = record
        saving = true
        saveFailed = false
        viewModelScope.launch {
            try {
                currentRecorder.save(record)
                result = record
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                saveFailed = true
            } finally {
                saving = false
            }
        }
    }

    /** 실패한 기록을 같은 저장 객체로 다시 시도한다. */
    fun retry() {
        pending?.let(::finish)
    }
}
