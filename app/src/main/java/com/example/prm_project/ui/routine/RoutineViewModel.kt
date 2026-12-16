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
import com.example.prm_project.chartgen.UserChart
import com.example.prm_project.chartgen.UserChartCodec
import com.example.prm_project.data.RoutineStore
import com.example.prm_project.data.UserChartStore
import com.example.prm_project.judge.userCharts
import com.example.prm_project.online.FirebaseChartShare
import com.example.prm_project.online.FirebaseRoutineShare
import com.example.prm_project.routine.ChartShare
import com.example.prm_project.routine.Routine
import com.example.prm_project.routine.RoutineShare
import com.example.prm_project.routine.ShareError
import com.example.prm_project.routine.ShareResult
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 내 루틴 목록, 공유 코드 올리기와 가져오기.
 *
 * 코드 하나로 루틴과 내 채보를 함께 받는다(루틴에 없으면 채보에서 찾는다). 내 채보가 든 루틴은 그 채보를 먼저 공유하고
 * 루틴에는 "code:채보코드"로 적는다. 받을 때 채보를 [userCharts]에 넣고 이 기기의 채보 id로 바꾼다.
 *
 * @param saveCharts 내 채보 목록([userCharts]) 전체를 디스크에 저장한다.
 */
class RoutineViewModel(
    private val load: () -> List<Routine>,
    private val save: suspend (List<Routine>) -> Unit,
    shareFactory: () -> RoutineShare,
    chartShareFactory: () -> ChartShare,
    private val saveCharts: suspend (List<UserChart>) -> Unit,
) : ViewModel() {
    private val share by lazy(shareFactory)
    private val chartShare by lazy(chartShareFactory)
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

    /**
     * 루틴 이름을 바꾼다. 앞뒤 공백을 없애고 [Routine.NAME_MAX]자로 자르며, 빈 이름이면 무시한다.
     * 이미 공유한 루틴은 이 기기의 이름만 바뀐다(공유 코드로 받는 이름은 올릴 때 이름 그대로).
     */
    fun rename(id: String, name: String) {
        val clean = Routine.cleanName(name).ifEmpty { return }
        update(routines.map { if (it.id == id) it.copy(name = clean) else it })
    }

    /** 이미 공유한 루틴은 같은 코드를 보여 주고, 처음이면 (안의 내 채보부터) 올려서 코드를 받아 저장한다. */
    fun share(routine: Routine) {
        if (routine.shareCode != null) {
            shared = routine
            return
        }
        remote({ uploadWithCharts(routine) }) { code ->
            val withCode = routine.copy(shareCode = code)
            update(routines.map { if (it.id == routine.id) withCode else it })
            shared = withCode
        }
    }

    /**
     * 코드의 루틴을 받아 내 루틴에 추가한다. 루틴에 없는 코드면 내 채보로 받는다. 이미 받은 코드면 다시 추가하지 않는다.
     * 루틴 안의 채보를 하나라도 못 받으면 루틴 전체를 받지 않는다(빠진 채보가 있는 루틴을 만들지 않는다).
     */
    fun import(code: String, onDone: () -> Unit) = remote({ download(code) }) { done ->
        message = done
        onDone()
    }

    /** 내 채보는 채보 코드를 받아(처음이면 올려서) "code:코드"로 바꾼 뒤 루틴을 올린다. 이 기기에 없는 채보는 뺀다. */
    private suspend fun uploadWithCharts(routine: Routine): ShareResult<String> {
        val ids = routine.chartIds.mapNotNull { id ->
            if (!id.startsWith(UserChartCodec.ID_PREFIX)) return@mapNotNull id
            val chart = userCharts.firstOrNull { it.id == id } ?: return@mapNotNull null
            val code = chart.shareCode ?: when (val uploaded = chartShare.upload(chart)) {
                is ShareResult.Done -> uploaded.value.also { c -> updateCharts(userCharts.map { if (it.id == id) it.copy(shareCode = c) else it }) }
                is ShareResult.Failed -> return uploaded
            }
            Routine.CODE_PREFIX + code
        }
        if (ids.isEmpty()) return ShareResult.Failed(ShareError.UNKNOWN)
        return share.upload(routine.copy(chartIds = ids))
    }

    /** 받은 결과를 알릴 문구. */
    private suspend fun download(code: String): ShareResult<String> {
        when (val routine = share.download(code)) {
            is ShareResult.Done -> return importRoutine(routine.value)
            is ShareResult.Failed -> if (routine.error != ShareError.NOT_FOUND) return routine
        }
        return when (val chart = chartShare.download(code)) {
            is ShareResult.Done -> {
                val (charts, _) = withChart(userCharts, chart.value)
                if (charts === userCharts) return ShareResult.Done("이미 있는 채보예요")
                updateCharts(charts)
                ShareResult.Done("'${chart.value.name}' 채보를 가져왔어요")
            }
            is ShareResult.Failed -> chart
        }
    }

    private suspend fun importRoutine(routine: Routine): ShareResult<String> {
        var charts = userCharts
        val ids = routine.chartIds.map { id ->
            if (!id.startsWith(Routine.CODE_PREFIX)) return@map id
            val code = id.removePrefix(Routine.CODE_PREFIX)
            charts.firstOrNull { it.shareCode == code }?.id ?: when (val chart = chartShare.download(code)) {
                is ShareResult.Done -> withChart(charts, chart.value).also { charts = it.first }.second
                is ShareResult.Failed -> return ShareResult.Failed(chart.error)
            }
        }
        if (charts !== userCharts) updateCharts(charts)
        // 추후 개선: 현재 채보를 먼저 받아 저장한 뒤에 "이미 있는 루틴"을 확인해, 지운 채보가 다시 생겨도 기존 루틴은 옛 id 를 가리킨 채로 남는다.
        //   계획: 이미 있는 루틴이면 그 루틴의 채보 id 도 새로 받은 id 로 고친다.
        if (routines.any { it.shareCode == routine.shareCode }) return ShareResult.Done("이미 있는 루틴이에요")
        update(routines + routine.copy(id = UUID.randomUUID().toString(), chartIds = ids))
        return ShareResult.Done("'${routine.name}' 루틴을 가져왔어요")
    }

    /** [chart]를 더한 목록과 그 채보의 이 기기 id. 같은 공유 코드의 채보가 이미 있으면 그것을 쓴다. */
    private fun withChart(charts: List<UserChart>, chart: UserChart): Pair<List<UserChart>, String> =
        charts.firstOrNull { it.shareCode != null && it.shareCode == chart.shareCode }?.let { charts to it.id } ?: ((charts + chart) to chart.id)

    /** 내 채보 목록을 바꾸고 저장한다. 저장에 실패하면 되돌린다. */
    private fun updateCharts(next: List<UserChart>) {
        val before = userCharts
        userCharts = next
        viewModelScope.launch {
            try {
                saveCharts(next)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                userCharts = before
                message = "채보를 저장하지 못했어요"
            }
        }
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
                RoutineViewModel(store::load, store::save, { FirebaseRoutineShare() }, { FirebaseChartShare() }, UserChartStore(context)::save)
            }
        }
    }
}
