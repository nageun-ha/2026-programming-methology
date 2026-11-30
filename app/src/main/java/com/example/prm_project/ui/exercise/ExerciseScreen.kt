package com.example.prm_project.ui.exercise

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.prm_project.judge.FakeExerciseSession
import com.example.prm_project.model.Chart
import com.example.prm_project.model.ExercisePhase
import com.example.prm_project.model.ExerciseRecord
import com.example.prm_project.model.ExerciseState
import com.example.prm_project.ui.theme.Prm_projectTheme

/** 운동 화면. 위 55% 카메라 슬롯(#19), 아래 45% 채보 영역(#30)으로 나눈다. */
@Composable
fun ExerciseScreen(
    factory: ViewModelProvider.Factory,
    onFinished: (ExerciseRecord) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ExerciseViewModel = viewModel(factory = factory),
    cameraContent: @Composable (Modifier) -> Unit = { CameraPlaceholder(it) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val latestOnFinished by rememberUpdatedState(onFinished)
    LaunchedEffect(viewModel) { viewModel.start() }
    LaunchedEffect(viewModel) { viewModel.finished.collect { latestOnFinished(it) } }

    val progress = if (viewModel.totalBeats <= 0) 0f else state.beatIndex.toFloat() / viewModel.totalBeats
    ExerciseLayout(viewModel.chart, state, progress, onStop = viewModel::finish, modifier, cameraContent)
}

/** 상태만 받아 그리는 위아래 반분할 레이아웃. */
@Composable
fun ExerciseLayout(
    chart: Chart,
    state: ExerciseState,
    progress: Float,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
    cameraContent: @Composable (Modifier) -> Unit = { CameraPlaceholder(it) },
) {
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Box(Modifier.fillMaxWidth().weight(0.55f)) {
            cameraContent(Modifier.fillMaxSize())
            TopBar(progress, onStop, Modifier.align(Alignment.TopCenter))
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        ChartLane(chart, state, Modifier.fillMaxWidth().weight(0.45f))
    }
}

@Composable
private fun TopBar(progress: Float, onStop: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .background(Color.Black.copy(alpha = 0.45f), CircleShape)
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LinearProgressIndicator(
            progress = { progress.coerceIn(0f, 1f) },
            modifier = Modifier.weight(1f).height(4.dp),
            color = MaterialTheme.colorScheme.primary,
            trackColor = Color.White.copy(alpha = 0.25f),
        )
        TextButton(
            onClick = onStop,
            modifier = Modifier.semantics { contentDescription = "운동 종료" },
        ) {
            Text("종료", color = Color.White)
        }
    }
}

@Composable
private fun CameraPlaceholder(modifier: Modifier = Modifier) {
    Box(modifier.background(Color(0xFF3A3A3C)), contentAlignment = Alignment.Center) {
        Text("Camera (#19)", color = Color(0xFF8E8E93))
    }
}

private val PreviewState = ExerciseState.INITIAL.copy(phase = ExercisePhase.PLAYING, beatIndex = 4, beatTimeMs = 4_500L)

@Preview(name = "Light", widthDp = 360, heightDp = 780)
@Composable
private fun ExerciseLightPreview() = Prm_projectTheme(darkTheme = false) {
    ExerciseLayout(FakeExerciseSession.DEFAULT_CHART, PreviewState, progress = 4f / 11f, onStop = {})
}

@Preview(name = "Dark", widthDp = 360, heightDp = 780)
@Composable
private fun ExerciseDarkPreview() = Prm_projectTheme(darkTheme = true) {
    ExerciseLayout(FakeExerciseSession.DEFAULT_CHART, PreviewState, progress = 4f / 11f, onStop = {})
}
