package com.example.prm_project.ui.userchart

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.prm_project.chartgen.GeneratedChart
import com.example.prm_project.chartgen.UserChart
import com.example.prm_project.chartgen.UserChartCodec
import com.example.prm_project.chartgen.analyzeVideo
import com.example.prm_project.data.UserChartStore
import com.example.prm_project.judge.userCharts
import com.example.prm_project.online.FirebaseChartShare
import com.example.prm_project.routine.ChartShare
import com.example.prm_project.routine.ShareResult
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 영상으로 채보 만들기(분석 → 미리보기 → 저장)와 내 채보 공유·가져오기·삭제.
 * 목록 자체는 [userCharts]에 있다(판정·채보 선택이 같은 목록을 본다). 여기서는 바꾸고 저장만 한다.
 */
class UserChartViewModel(
    private val analyze: suspend (Uri, String, (Float) -> Unit) -> GeneratedChart?,
    private val save: suspend (List<UserChart>) -> Unit,
    shareFactory: () -> ChartShare,
) : ViewModel() {
    private val share by lazy(shareFactory)
    private var job: Job? = null

    /** 분석 중이면 0~1, 아니면 null. */
    var progress by mutableStateOf<Float?>(null)
        private set

    /** 분석이 끝나 저장을 기다리는 채보. */
    var preview by mutableStateOf<UserChart?>(null)
        private set

    /** 분석은 끝났지만 자세를 찾지 못했다. */
    var notFound by mutableStateOf(false)
        private set

    var busy by mutableStateOf(false)
        private set

    var message by mutableStateOf<String?>(null)
        private set

    /** 공유 코드를 받은 채보. 화면이 코드 창을 닫으면 null로 돌린다. */
    var shared by mutableStateOf<UserChart?>(null)

    // 추후 개선: 현재 분석은 viewModelScope 에서만 돌아, 다른 앱으로 간 사이 프로세스가 종료되면 진행 상황이 사라진다(안내 없음).
    //   계획: 분석 중 표시를 SavedStateHandle 에 남겨 복원 시 "앱을 나가서 분석이 멈췄어요"를 안내하고, 필요하면 포그라운드 서비스로 옮긴다.
    fun analyze(uri: Uri) {
        job?.cancel()
        preview = null
        notFound = false
        progress = 0f
        job = viewModelScope.launch {
            val id = UserChartCodec.newId()
            try {
                val generated = analyze(uri, id) { p -> progress = p }
                preview = generated?.let { UserChart.from(id, "내 채보 ${userCharts.size + 1}", it) }
                notFound = generated == null
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                notFound = true // 열 수 없는 영상·코덱 오류도 "못 찾음"으로 안내한다
            } finally {
                progress = null
            }
        }
    }

    fun cancelAnalysis() {
        job?.cancel()
        progress = null
    }

    /** 미리보기 채보를 [name]으로 저장한다. */
    fun savePreview(name: String, onDone: () -> Unit) {
        val chart = preview ?: return
        update(userCharts + chart.copy(name = UserChartCodec.cleanName(name).ifEmpty { chart.name }))
        preview = null
        onDone()
    }

    fun discardPreview() {
        preview = null
        notFound = false
    }

    // 추후 개선: 현재 루틴은 손대지 않아, 같은 세션에서 그 루틴을 시작하면 chartOption 이 모르는 id 대신 기본 채보를 재생한다.
    //   계획: 루틴에서도 이 id 를 빼고(cascade), 삭제 확인창에 "루틴 N개에서도 빠져요"를 보여 준다.
    fun delete(id: String) = update(userCharts.filterNot { it.id == id })

    /**
     * 내 채보 이름을 바꾼다. 앞뒤 공백을 없애고 [UserChartCodec.NAME_MAX]자로 자르며, 빈 이름이면 무시한다.
     * 이미 공유한 채보는 이 기기의 이름만 바뀐다(공유 코드로 받는 이름은 올릴 때 이름 그대로).
     */
    fun rename(id: String, name: String) {
        val clean = UserChartCodec.cleanName(name).ifEmpty { return }
        update(userCharts.map { if (it.id == id) it.copy(name = clean) else it })
    }

    /** 이미 공유한 채보는 같은 코드를 보여 주고, 처음이면 올려서 코드를 받아 저장한다. */
    fun share(chart: UserChart) {
        if (chart.shareCode != null) {
            shared = chart
            return
        }
        remote({ share.upload(chart) }) { code ->
            val withCode = chart.copy(shareCode = code)
            update(userCharts.map { if (it.id == chart.id) withCode else it })
            shared = withCode
        }
    }

    /** 코드의 채보를 받아 내 채보에 추가한다. 이미 받은 코드면 다시 추가하지 않는다. */
    fun import(code: String, onDone: () -> Unit) = remote({ share.download(code) }) { chart ->
        val exists = userCharts.any { it.shareCode == chart.shareCode }
        if (!exists) update(userCharts + chart)
        message = if (exists) "이미 있는 채보예요" else "'${chart.name}' 채보를 가져왔어요"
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

    // 추후 개선: 현재 저장마다 따로 launch 해 순서가 꼬일 수 있다(공유 직후 삭제 시 옛 목록이 나중에 기록). 실패 시 되돌리기가 그 사이 다른 변경까지 되돌린다.
    //   계획: RoutineViewModel 처럼 saveLock 으로 최신 목록만 저장하고, 내 채보 저장은 한 곳(저장소 객체)으로 모은다.
    private fun update(next: List<UserChart>) {
        val before = userCharts
        userCharts = next
        viewModelScope.launch {
            try {
                save(next)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                userCharts = before
                message = "채보를 저장하지 못했어요"
            }
        }
    }

    companion object {
        fun factory(context: Context): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val store = UserChartStore(context)
                UserChartViewModel({ uri, id, onProgress -> analyzeVideo(context, uri, id, onProgress) }, store::save) { FirebaseChartShare() }
            }
        }
    }
}
