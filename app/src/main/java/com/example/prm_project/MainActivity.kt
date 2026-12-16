package com.example.prm_project

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat.checkSelfPermission
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.ViewModelProvider
import com.example.prm_project.battle.BattleRules
import com.example.prm_project.clip.ClipRecorder
import com.example.prm_project.judge.ExerciseSession
import com.example.prm_project.model.ExercisePhase
import java.io.File
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.lifecycle.viewModelScope
import com.example.prm_project.data.CalibrationConfigStore
import com.example.prm_project.data.RecordDatabase
import com.example.prm_project.data.RecordRepository
import com.example.prm_project.judge.DEMO_CHART
import com.example.prm_project.judge.FramingHint
import com.example.prm_project.judge.FramingStabilizer
import com.example.prm_project.judge.judgeFraming
import com.example.prm_project.judge.RealExerciseSession
import com.example.prm_project.judge.allPoses
import com.example.prm_project.judge.userCharts
import com.example.prm_project.data.UserChartStore
import com.example.prm_project.model.CalibrationConfig
import com.example.prm_project.model.Chart
import com.example.prm_project.model.ExerciseRecord
import com.example.prm_project.model.PoseFrame
import com.example.prm_project.pose.CameraPoseSource
import com.example.prm_project.pose.CameraPreview
import com.example.prm_project.pose.PoseCameraView
import com.example.prm_project.ui.exercise.ExerciseScreen
import com.example.prm_project.ui.exercise.ExerciseViewModel
import com.example.prm_project.ui.navigation.WorkoutNavigation
import com.example.prm_project.ui.record.ExerciseGrassRoute
import com.example.prm_project.ui.theme.Prm_projectTheme
import kotlinx.coroutines.flow.Flow

/** 홈에서 운동, 결과, 기록 화면으로 이동하는 앱 진입점이다. */
class MainActivity : ComponentActivity() {
    /** 카메라 포즈 인식으로 판정한 운동 기록을 Room에 저장하는 흐름을 연결한다. */
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 운동·대결 중에는 화면을 만지지 않으므로 기기 자동 꺼짐 시간이 짧으면 플레이 도중 화면이 꺼진다.
        // 추후 개선: 현재 시연용으로 앱 전체에서 화면 꺼짐을 막아 둬, 타이틀·기록 화면에서도 배터리를 쓴다.
        //   계획: 운동·대결·분석 화면에서만 Modifier.keepScreenOn 류로 켠다.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableEdgeToEdge()
        // 루틴·이어 하던 운동이 내 채보를 찾을 수 있게 화면보다 먼저 읽는다(작은 환경설정 파일 하나).
        userCharts = UserChartStore(this).load()
        setContent {
            val repository = remember {
                RecordRepository(RecordDatabase.getInstance(applicationContext).exerciseRecordDao())
            }
            // 시안(#8)과 발표 덱에 맞춰 어두운 테마(검정 + 라임)로 고정한다
            Prm_projectTheme(darkTheme = true) {
                Scaffold { padding ->
                    WorkoutNavigation(
                        repository = repository,
                        exercise = { chart, onFinished, onCancelReady, exitConfirmationVisible ->
                            CameraExercise(chart, onFinished, onCancelReady, exitConfirmationVisible)
                        },
                        records = { ExerciseGrassRoute(repository) },
                        battleCamera = { chart, render -> CameraJudging(BattleRules::calibration, chart, recordClip = true, content = render) },
                        modifier = Modifier.padding(padding).consumeWindowInsets(padding),
                    )
                }
            }
        }
    }
}

/**
 * 카메라 판정으로 운동한다. 권한이 없으면 운동 화면 대신 [CameraPreview]의 권한 안내를 전체 칸에 보여
 * 준비 오버레이에 가리지 않게 하고, 권한 창·설정에서 돌아오면 다시 확인한다.
 */
@Composable
private fun CameraExercise(
    chart: Chart,
    onFinished: (ExerciseRecord) -> Unit,
    onCancelReady: () -> Unit,
    exitConfirmationVisible: Boolean,
) = CameraJudging({ it }, chart, recordClip = true) { factory, framing, frames, camera ->
    ExerciseScreen(factory, onFinished, onCancelReady, exitConfirmationVisible, framingHint = framing, cameraContent = camera, poseFrames = frames)
}

/**
 * 카메라 권한을 확인하고, 카메라 판정 세션 팩토리와 자세 안내, 자세 프레임, 카메라 화면을 [content]에 넘긴다.
 * [calibrate]는 저장된 보정값을 이 운동에 맞게 바꾼다(대결은 허용 오차 보정을 0으로 고정).
 * [chart]는 할 채보다(대결은 두 사람이 같은 [DEMO_CHART]를 한다). [recordClip]이면 운동 장면을 결과 화면에서 저장할 수 있는 클립으로 녹화한다.
 */
@Composable
private fun CameraJudging(
    calibrate: (CalibrationConfig) -> CalibrationConfig,
    chart: Chart = DEMO_CHART,
    recordClip: Boolean = false,
    content: @Composable (ViewModelProvider.Factory, FramingHint, Flow<PoseFrame>, @Composable (Modifier) -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val hasPermission = { checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED }
    var granted by remember { mutableStateOf(hasPermission()) }
    LifecycleResumeEffect(Unit) {
        granted = hasPermission()
        onPauseOrDispose {}
    }
    if (!granted) return CameraPreview(Modifier.fillMaxSize())

    // 운동 목적지에 묶인 ViewModel이라 회전해도 같은 카메라 소스를 세션과 화면이 함께 쓴다
    val camera = viewModel<CameraPoseHolder>()
    val factory = remember(camera, chart) {
        ExerciseViewModel.factory(chart) { scope, selected ->
            RealExerciseSession(scope, camera.source.frames, selected, allPoses(), calibrate(camera.calibration))
                .let { if (recordClip) camera.recordClip(it) else it }
        }
    }
    // 프레임이 없으면(사람 없음) NOT_VISIBLE로 남아 준비 카운트다운이 멈춘다.
    // 화면에 돌아올 때마다 처음부터 센다. 카메라가 꺼져 있던 동안의 안내로 카운트다운이 줄지 않게 한다.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val framing by produceState(FramingHint.NOT_VISIBLE, camera, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            value = FramingHint.NOT_VISIBLE
            val stabilizer = FramingStabilizer()
            camera.source.frames.collect { value = stabilizer.update(judgeFraming(it), it.timestampMs).hint }
        }
    }
    content(factory, framing, camera.source.frames) {
        PoseCameraView(camera.source.frames, it, analyzer = camera.source.analyzer)
    }
}

/** 운동 화면 하나가 쓰는 카메라 포즈 소스. 운동 목적지를 벗어나면 닫는다(카메라 자체는 [PoseCameraView]가 해제한다). */
class CameraPoseHolder(application: Application) : AndroidViewModel(application) {
    val source = CameraPoseSource(application)
    val calibration = CalibrationConfigStore(application).load()
    private var clip: ClipRecorder? = null
    private var clipJob: Job? = null

    /**
     * [session]이 진행되는 동안(첫 PLAYING부터) 쇼츠용 클립을 녹화한다. 운동이 끝나거나 [ExerciseSession.stop]되면
     * 파일을 닫아 결과 화면에서 저장할 수 있게 한다. 끝내지 않고 나가면 [onCleared]에서 지운다.
     */
    fun recordClip(session: ExerciseSession): ExerciseSession {
        clipJob?.cancel()
        clip?.close()
        val recorder = ClipRecorder(File(getApplication<Application>().cacheDir, "clips/workout.mp4")).also { clip = it }
        source.onCameraFrame = recorder::offer
        clipJob = viewModelScope.launch {
            launch { source.frames.collect { recorder.pose = it } }
            session.state.collect {
                recorder.state = it
                if (it.phase == ExercisePhase.PLAYING) recorder.start()
                if (it.phase == ExercisePhase.FINISHED) recorder.stop()
            }
        }
        return object : ExerciseSession by session {
            override fun stop(): ExerciseRecord = session.stop().also { recorder.stop() }
        }
    }

    override fun onCleared() {
        source.onCameraFrame = null
        clip?.close()
        source.close()
    }
}
