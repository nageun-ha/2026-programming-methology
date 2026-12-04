package com.example.prm_project.ui.exercise

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.prm_project.judge.FakeExerciseSession
import com.example.prm_project.judge.TARGET_POSES
import com.example.prm_project.model.*
import com.example.prm_project.ui.theme.LocalGradeColors
import com.example.prm_project.ui.theme.Prm_projectTheme
import java.util.UUID

/**
 * 운동 화면. 위 45% 카메라 슬롯(#19), 아래 55% 채보 영역(#30)으로 나눈다 (#90).
 * [sessionKey]는 회전 시 유지되고 화면 재진입 시 새로 발급되어 종료된 ViewModel 재사용을 막는다.
 */
@Composable
fun ExerciseScreen(
    factory: ViewModelProvider.Factory,
    onFinished: (ExerciseRecord) -> Unit,
    modifier: Modifier = Modifier,
    sessionKey: String = rememberSaveable { UUID.randomUUID().toString() },
    viewModel: ExerciseViewModel = viewModel(key = sessionKey, factory = factory),
    cameraContent: @Composable (Modifier) -> Unit = { CameraPlaceholder(it) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val combo by viewModel.combo.collectAsStateWithLifecycle()
    val latestOnFinished by rememberUpdatedState(onFinished)
    LaunchedEffect(viewModel) { viewModel.start() }
    LaunchedEffect(viewModel) { viewModel.finished.collect { latestOnFinished(it) } }

    ExerciseLayout(
        chart = viewModel.chart,
        state = state,
        progress = beatProgress(state, viewModel.totalBeats),
        onStop = viewModel::finish,
        modifier = modifier,
        combo = combo,
        cameraContent = cameraContent,
    )
}

internal fun beatProgress(state: ExerciseState, totalBeats: Int): Float = when {
    totalBeats <= 0 || state.startedAtMs == 0L -> 0f
    state.phase == ExercisePhase.FINISHED -> 1f
    else -> ((state.beatIndex + 1f) / totalBeats).coerceIn(0f, 1f)
}

/** 상태만 받아 그리는 위아래 반분할 레이아웃. */
@Composable
fun ExerciseLayout(
    chart: Chart,
    state: ExerciseState,
    progress: Float,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
    combo: Int = 0,
    cameraContent: @Composable (Modifier) -> Unit = { CameraPlaceholder(it) },
) {
    val poseMap = remember { TARGET_POSES.associateBy { it.id } }
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Box(Modifier.fillMaxWidth().weight(0.45f)) {
            cameraContent(Modifier.fillMaxSize())
            TopBar(progress, onStop, Modifier.align(Alignment.TopCenter))
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        Box(Modifier.fillMaxWidth().weight(0.55f)) {
            ChartLane(
                chart = chart,
                state = state,
                modifier = Modifier.fillMaxSize(),
                poseBones = { id -> poseMap[id]?.boneDirections },
            )
            val visibleResult = state.lastResult?.takeIf {
                state.phase == ExercisePhase.PLAYING && state.beatIndex - it.beatIndex <= 1
            }
            BeatGradeHeader(
                result = visibleResult,
                combo = if (state.phase == ExercisePhase.PLAYING) combo else 0,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        }
    }
}

@Composable
private fun BeatGradeHeader(result: JudgeResult?, combo: Int, modifier: Modifier = Modifier) {
    val pop = remember { Animatable(1f) }
    var lastPoppedBeat by remember { mutableIntStateOf(-1) }
    LaunchedEffect(result?.beatIndex) {
        if (result != null && result.beatIndex != lastPoppedBeat) {
            lastPoppedBeat = result.beatIndex
            pop.snapTo(1.16f)
            pop.animateTo(1f, tween(180))
        }
    }
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (result != null) {
            Text(
                text = result.grade.name,
                color = LocalGradeColors.current.of(result.grade),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Black,
                modifier = Modifier.graphicsLayer {
                    scaleX = pop.value
                    scaleY = pop.value
                },
            )
        } else {
            Spacer(Modifier)
        }
        if (combo > 0) {
            Text(
                text = "$combo COMBO",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
        }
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

private val PreviewState = ExerciseState.INITIAL.copy(
    phase = ExercisePhase.PLAYING,
    startedAtMs = 1L,
    beatIndex = 4,
    beatTimeMs = 4_500L,
    lastResult = JudgeResult("fake_b", Grade.PERFECT, false, 4, 4_000L),
)

@Preview(name = "Light", widthDp = 360, heightDp = 780)
@Composable
private fun ExerciseLightPreview() = Prm_projectTheme(darkTheme = false) {
    ExerciseLayout(FakeExerciseSession.DEFAULT_CHART, PreviewState, beatProgress(PreviewState, 11), onStop = {}, combo = 3)
}

@Preview(name = "Dark", widthDp = 360, heightDp = 780)
@Composable
private fun ExerciseDarkPreview() = Prm_projectTheme(darkTheme = true) {
    ExerciseLayout(FakeExerciseSession.DEFAULT_CHART, PreviewState, beatProgress(PreviewState, 11), onStop = {}, combo = 3)
}
