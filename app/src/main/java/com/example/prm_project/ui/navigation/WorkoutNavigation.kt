package com.example.prm_project.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.prm_project.data.RecordRepository
import com.example.prm_project.model.ExerciseRecord
import com.example.prm_project.ui.result.ExerciseResultScreen
import java.util.UUID

private const val EXERCISE_ROUTE = "exercise/{workoutId}"

/** 홈, 운동, 결과, 기록 화면을 연결한다. 운동과 기록 화면은 호출자가 제공한다. */
@Composable
fun WorkoutNavigation(
    repository: RecordRepository,
    exercise: @Composable ((ExerciseRecord) -> Unit) -> Unit,
    records: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    state: WorkoutNavigationState = viewModel(),
) {
    val nav = rememberNavController()
    var activeWorkoutId by rememberSaveable { mutableStateOf<String?>(null) }
    val home = { nav.popBackStack("home", inclusive = false); Unit }
    NavHost(nav, startDestination = "home", modifier = modifier) {
        composable("home") {
            LaunchedEffect(Unit) {
                activeWorkoutId?.let { nav.navigate("exercise/$it") { launchSingleTop = true } }
            }
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("POSE BEAT", style = MaterialTheme.typography.headlineMedium)
                Button(
                    onClick = {
                        if (nav.currentDestination?.route == "home" && !state.saving && !state.saveFailed) {
                            val workoutId = UUID.randomUUID().toString()
                            activeWorkoutId = workoutId
                            nav.navigate("exercise/$workoutId") { launchSingleTop = true }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !state.saving && !state.saveFailed,
                ) { Text("운동 시작") }
                TextButton(
                    onClick = { nav.navigate("record") { launchSingleTop = true } },
                    enabled = !state.saving,
                ) { Text("운동 기록") }
            }
        }
        composable(EXERCISE_ROUTE) { entry ->
            val workoutId = checkNotNull(entry.arguments?.getString("workoutId"))
            val ready = produceState(false, entry, state, repository) {
                state.start(workoutId, repository)
                value = true
            }.value
            if (!ready) return@composable
            var confirmDiscard by rememberSaveable { mutableStateOf(false) }
            BackHandler {
                if (state.saveFailed) {
                    confirmDiscard = true
                } else if (!state.saving) {
                    activeWorkoutId = null
                    nav.popBackStack()
                }
            }
            if (confirmDiscard && state.saveFailed) {
                AlertDialog(
                    onDismissRequest = { confirmDiscard = false },
                    title = { Text("저장하지 않고 나갈까요?") },
                    text = { Text("저장하지 않은 운동 기록은 사라져요.") },
                    confirmButton = { TextButton(onClick = {
                        state.discardFailedRecord()
                        activeWorkoutId = null
                        home()
                    }) { Text("나가기") } },
                    dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("계속하기") } },
                )
            }
            LaunchedEffect(state.result) {
                if (state.result != null) {
                    activeWorkoutId = null
                    nav.navigate("result") { popUpTo(EXERCISE_ROUTE) { inclusive = true } }
                }
            }
            Column {
                if (state.saveFailed) {
                    Text("운동 기록을 저장하지 못했어요")
                    TextButton(onClick = state::retry) { Text("다시 저장") }
                    TextButton(onClick = { confirmDiscard = true }) { Text("저장하지 않고 나가기") }
                }
                if (!state.saveFailed && !state.saving && state.result == null) Column(Modifier.weight(1f)) {
                    exercise { record -> state.finish(workoutId, record) }
                }
            }
        }
        composable("result") {
            val record = state.result
            if (record == null) {
                LaunchedEffect(Unit) { home() }
            } else {
                Column {
                    ExerciseResultScreen(record, Modifier.weight(1f))
                    Row {
                        TextButton(onClick = { nav.navigate("record") }) { Text("운동 기록") }
                        TextButton(onClick = home) { Text("홈") }
                    }
                }
            }
        }
        composable("record") {
            Column {
                Column(Modifier.weight(1f)) { records() }
                TextButton(onClick = home) { Text("홈") }
            }
        }
    }
}
