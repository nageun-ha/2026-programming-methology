package com.example.prm_project.ui.navigation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.prm_project.data.RecordRepository
import com.example.prm_project.model.ExerciseRecord
import com.example.prm_project.ui.result.ExerciseResultScreen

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
    val home = { nav.popBackStack("home", inclusive = false); Unit }
    NavHost(nav, startDestination = "home", modifier = modifier) {
        composable("home") {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("POSE BEAT", style = MaterialTheme.typography.headlineMedium)
                Button(
                    onClick = {
                        state.start(repository)
                        nav.navigate("exercise")
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !state.saving,
                ) { Text("운동 시작") }
                TextButton(onClick = { nav.navigate("record") }) { Text("운동 기록") }
            }
        }
        composable("exercise") {
            LaunchedEffect(state.result) {
                if (state.result != null) nav.navigate("result") {
                    popUpTo("exercise") { inclusive = true }
                }
            }
            Column {
                if (state.saveFailed) {
                    Text("운동 기록을 저장하지 못했어요")
                    TextButton(onClick = state::retry) { Text("다시 저장") }
                }
                Column(Modifier.weight(1f)) { exercise(state::finish) }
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
