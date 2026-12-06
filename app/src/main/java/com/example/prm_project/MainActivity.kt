package com.example.prm_project

import android.app.Application
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.prm_project.data.CalibrationConfigStore
import com.example.prm_project.data.RecordDatabase
import com.example.prm_project.data.RecordRepository
import com.example.prm_project.judge.DEMO_CHART
import com.example.prm_project.judge.FramingHint
import com.example.prm_project.judge.FramingStabilizer
import com.example.prm_project.judge.judgeFraming
import com.example.prm_project.judge.RealExerciseSession
import com.example.prm_project.judge.TARGET_POSES
import com.example.prm_project.pose.CameraPoseSource
import com.example.prm_project.pose.PoseCameraView
import com.example.prm_project.ui.exercise.ExerciseScreen
import com.example.prm_project.ui.exercise.ExerciseViewModel
import com.example.prm_project.ui.navigation.WorkoutNavigation
import com.example.prm_project.ui.record.ExerciseGrassRoute
import com.example.prm_project.ui.theme.Prm_projectTheme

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
                        exercise = { onFinished ->
                            // 운동 목적지에 묶인 ViewModel이라 회전해도 같은 카메라 소스를 세션과 화면이 함께 쓴다
                            val camera = viewModel<CameraPoseHolder>()
                            val factory = remember(camera) {
                                ExerciseViewModel.factory(DEMO_CHART) { scope, chart ->
                                    RealExerciseSession(scope, camera.source.frames, chart, POSES, camera.calibration)
                                }
                            }
                            // 프레임이 없으면(권한 없음·사람 없음) NOT_VISIBLE로 남아 준비 카운트다운이 멈춘다
                            val framing by produceState(FramingHint.NOT_VISIBLE, camera) {
                                val stabilizer = FramingStabilizer()
                                camera.source.frames.collect { value = stabilizer.update(judgeFraming(it), it.timestampMs).hint }
                            }
                            ExerciseScreen(factory, onFinished, framingHint = framing, cameraContent = {
                                PoseCameraView(camera.source.frames, it, analyzer = camera.source.analyzer)
                            })
                        },
                        records = { ExerciseGrassRoute(repository) },
                        modifier = Modifier.padding(padding).consumeWindowInsets(padding),
                    )
                }
            }
        }
    }
}

private val POSES = TARGET_POSES.associateBy { it.id }

/** 운동 화면 하나가 쓰는 카메라 포즈 소스. 운동 목적지를 벗어나면 닫는다(카메라 자체는 [PoseCameraView]가 해제한다). */
class CameraPoseHolder(application: Application) : AndroidViewModel(application) {
    val source = CameraPoseSource(application)
    val calibration = CalibrationConfigStore(application).load()

    override fun onCleared() = source.close()
}
