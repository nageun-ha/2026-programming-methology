package com.example.prm_project.ui.routine

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.prm_project.data.RoutineStore
import com.example.prm_project.online.FirebaseRoutineShare
import com.example.prm_project.routine.Routine
import com.example.prm_project.routine.RoutineShare
import com.example.prm_project.routine.ShareResult
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 내 루틴 목록, 공유 코드 올리기와 가져오기. */
class RoutineViewModel(
    private val load: () -> List<Routine>,
    private val save: suspend (List<Routine>) -> Unit,
    shareFactory: () -> RoutineShare,
) : ViewModel() {
    private val share by lazy(shareFactory)
    private val saveLock = Mutex()

    var routines by mutableStateOf(load())
        private set

    /** 공유·가져오기 중이면 true. */
    var busy by mutableStateOf(false)
        private set

    /** 마지막 오류 문구. 화면이 보여 준 뒤 [clearMessage]로 지운다. */
    var message by mutableStateOf<String?>(null)
        private set

    /** 공유 코드를 받은 루틴. 화면이 코드 창을 보여 주고 닫으면 null로 돌린다. */
    var shared by mutableStateOf<Routine?>(null)

    fun find(id: String?): Routine? = routines.firstOrNull { it.id == id }

    fun add(name: String, chartIds: List<String>) {
        val routine = Routine(UUID.randomUUID().toString(), Routine.cleanName(name), chartIds.take(Routine.MAX_STEPS))
        if (routine.name.isNotEmpty() && routine.chartIds.isNotEmpty()) update(routines + routine)
    }

    fun delete(id: String) = update(routines.filterNot { it.id == id })

    /** 이미 공유한 루틴은 같은 코드를 보여 주고, 처음이면 올려서 코드를 받아 저장한다. */
    fun share(routine: Routine) {
        if (routine.shareCode != null) {
            shared = routine
            return
        }
        remote({ share.upload(routine) }) { code ->
            val withCode = routine.copy(shareCode = code)
            update(routines.map { if (it.id == routine.id) withCode else it })
            shared = withCode
        }
    }

    /** 코드의 루틴을 받아 내 루틴에 추가한다. 이미 받은 코드면 다시 추가하지 않는다. */
    fun import(code: String, onDone: () -> Unit) = remote({ share.download(code) }) { routine ->
        if (routines.none { it.shareCode == routine.shareCode }) update(routines + routine.copy(id = UUID.randomUUID().toString()))
        message = "'${routine.name}' 루틴을 가져왔어요"
        onDone()
    }

    fun clearMessage() {
        message = null
    }

    private fun <T> remote(request: suspend () -> ShareResult<T>, onDone: (T) -> Unit) {
        if (busy) return
        busy = true
        message = null
        viewModelScope.launch {
            when (val result = request()) {
                is ShareResult.Done -> onDone(result.value)
                is ShareResult.Failed -> message = result.error.message
            }
            busy = false
        }
    }

    /** 화면 목록을 바로 바꾸고 디스크에 저장한다. 저장에 실패하면 저장된 목록으로 되돌린다. */
    private fun update(next: List<Routine>) {
        routines = next
        viewModelScope.launch {
            try {
                // 순서가 뒤바뀌어 옛 목록이 나중에 저장되지 않게, 잠금 안에서 그때의 최신 목록을 저장한다.
                saveLock.withLock { save(routines) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                routines = load()
                message = "루틴을 저장하지 못했어요"
            }
        }
    }

    companion object {
        fun factory(context: Context): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val store = RoutineStore(context)
                RoutineViewModel(store::load, store::save) { FirebaseRoutineShare() }
            }
        }
    }
}
