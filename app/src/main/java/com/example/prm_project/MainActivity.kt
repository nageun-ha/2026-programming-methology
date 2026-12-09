package com.example.prm_project

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.example.prm_project.data.RecordDatabase
import com.example.prm_project.data.RecordRepository
import com.example.prm_project.judge.FakeExerciseSession
import com.example.prm_project.ui.exercise.ExerciseScreen
import com.example.prm_project.ui.exercise.ExerciseViewModel
import com.example.prm_project.ui.navigation.WorkoutNavigation
import com.example.prm_project.ui.record.ExerciseGrassRoute
import com.example.prm_project.ui.theme.Prm_projectTheme

/** 홈에서 운동, 결과, 기록 화면으로 이동하는 앱 진입점이다. */
class MainActivity : ComponentActivity() {
    /** 데모 세션의 완료 기록을 Room에 저장하는 흐름을 연결한다. */
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val repository = remember {
                RecordRepository(RecordDatabase.getInstance(applicationContext).exerciseRecordDao())
            }
            val factory = remember {
                ExerciseViewModel.factory(FakeExerciseSession.DEFAULT_CHART) { scope, chart ->
                    FakeExerciseSession(scope = scope, chart = chart)
                }
            }
            Prm_projectTheme {
                Scaffold { padding ->
                    WorkoutNavigation(
                        repository = repository,
                        exercise = { onFinished, onCancelReady, exitConfirmationVisible ->
                            ExerciseScreen(factory, onFinished, onCancelReady, exitConfirmationVisible)
                        },
                        records = { ExerciseGrassRoute(repository) },
                        modifier = Modifier.padding(padding).consumeWindowInsets(padding),
                    )
                }
            }
        }
    }
}
