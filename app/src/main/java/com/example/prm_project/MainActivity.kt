package com.example.prm_project

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.Bundle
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
import com.example.prm_project.data.CalibrationConfigStore
import com.example.prm_project.data.RecordDatabase
import com.example.prm_project.data.RecordRepository
import com.example.prm_project.judge.DEMO_CHART
import com.example.prm_project.judge.FramingHint
import com.example.prm_project.judge.FramingStabilizer
import com.example.prm_project.judge.judgeFraming
import com.example.prm_project.judge.RealExerciseSession
import com.example.prm_project.judge.TARGET_POSES
import com.example.prm_project.model.CalibrationConfig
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
        enableEdgeToEdge()
        setContent {
            val repository = remember {
                RecordRepository(RecordDatabase.getInstance(applicationContext).exerciseRecordDao())
            }
            Prm_projectTheme {
                Scaffold { padding ->
                    WorkoutNavigation(
                        repository = repository,
                        exercise = { onFinished, onCancelReady, exitConfirmationVisible ->
                            CameraExercise(onFinished, onCancelReady, exitConfirmationVisible)
                        },
                        records = { ExerciseGrassRoute(repository) },
                        battleCamera = { render -> CameraJudging(BattleRules::calibration, render) },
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
    onFinished: (ExerciseRecord) -> Unit,
    onCancelReady: () -> Unit,
    exitConfirmationVisible: Boolean,
) = CameraJudging({ it }) { factory, framing, frames, camera ->
    ExerciseScreen(factory, onFinished, onCancelReady, exitConfirmationVisible, framingHint = framing, cameraContent = camera, poseFrames = frames)
}

/**
 * 카메라 권한을 확인하고, 카메라 판정 세션 팩토리와 자세 안내, 자세 프레임, 카메라 화면을 [content]에 넘긴다.
 * [calibrate]는 저장된 보정값을 이 운동에 맞게 바꾼다(대결은 허용 오차 보정을 0으로 고정).
 */
@Composable
private fun CameraJudging(
    calibrate: (CalibrationConfig) -> CalibrationConfig,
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
    val factory = remember(camera) {
        ExerciseViewModel.factory(DEMO_CHART) { scope, chart ->
            RealExerciseSession(scope, camera.source.frames, chart, POSES, calibrate(camera.calibration))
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

private val POSES = TARGET_POSES.associateBy { it.id }

/** 운동 화면 하나가 쓰는 카메라 포즈 소스. 운동 목적지를 벗어나면 닫는다(카메라 자체는 [PoseCameraView]가 해제한다). */
class CameraPoseHolder(application: Application) : AndroidViewModel(application) {
    val source = CameraPoseSource(application)
    val calibration = CalibrationConfigStore(application).load()

    override fun onCleared() = source.close()
}
