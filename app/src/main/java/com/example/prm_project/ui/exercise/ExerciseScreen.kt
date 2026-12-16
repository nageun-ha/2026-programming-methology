package com.example.prm_project.ui.exercise

import android.content.res.Configuration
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
import com.example.prm_project.judge.FramingHint
import com.example.prm_project.judge.TARGET_POSES
import com.example.prm_project.model.*
import com.example.prm_project.pose.FakePoseSource
import com.example.prm_project.ui.theme.LocalGradeColors
import com.example.prm_project.ui.theme.Prm_projectTheme
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * 운동 화면. 위 45% 카메라 슬롯(#19), 아래 55% 채보 영역(#30)으로 나눈다 (#90).
 * [sessionKey]는 회전 시 유지되고 화면 재진입 시 새로 발급되어 종료된 ViewModel 재사용을 막는다.
 *
 * 대결에서 쓰는 인자(기본값이면 혼자 운동하기와 같다):
 * - [onReady]: 카운트다운이 끝났을 때 부른다. null이면 바로 운동을 시작한다.
 * - [readyWaitingMessage]: 있으면 카운트다운을 세지 않고 준비 화면에 이 문구를 보여 준다.
 * - [onStopPlaying]: 운동 중 종료 버튼. null이면 바로 운동을 끝낸다.
 * - [hud]: 채보 영역 아래쪽에 겹쳐 그린다.
 * - [showCombo]: false면 [ExerciseState.combo] 표시를 숨긴다.
 *
 * [poseFrames]가 있으면 채보를 위로 올리고 모범 자세 위에 내 자세를 겹쳐 보여 준다([PoseComparePanel]).
 * 내 자세는 [poseFrames] 대신 채보를 따라 하는 [ExerciseViewModel.followFrames]로 그린다.
 */
@Composable
fun ExerciseScreen(
    factory: ViewModelProvider.Factory,
    onFinished: (ExerciseRecord) -> Unit,
    onCancelReady: () -> Unit,
    exitConfirmationVisible: Boolean = false,
    modifier: Modifier = Modifier,
    sessionKey: String = rememberSaveable { UUID.randomUUID().toString() },
    viewModel: ExerciseViewModel = viewModel(key = sessionKey, factory = factory),
    framingHint: FramingHint = FramingHint.OK,
    readyDurationMs: Long = DEFAULT_READY_MS,
    cameraContent: @Composable (Modifier) -> Unit = { CameraPlaceholder(it) },
    onReady: (() -> Unit)? = null,
    readyWaitingMessage: String? = null,
    onStopPlaying: (() -> Unit)? = null,
    hud: @Composable (Modifier) -> Unit = {},
    showCombo: Boolean = true,
    poseFrames: Flow<PoseFrame>? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val latestOnFinished by rememberUpdatedState(onFinished)
    val latestHint by rememberUpdatedState(framingHint)
    val latestOnReady by rememberUpdatedState(onReady)
    var readyRemainingMs by rememberSaveable(sessionKey) { mutableLongStateOf(readyDurationMs) }
    LaunchedEffect(viewModel, state.phase, exitConfirmationVisible) {
        if (state.phase != ExercisePhase.READY || exitConfirmationVisible) return@LaunchedEffect
        if (readyWaitingMessage != null) return@LaunchedEffect
        // 프로세스가 종료된 뒤 새 ViewModel로 복원되면 저장된 남은 시간이 0일 수 있으니 준비를 다시 한다.
        if (readyRemainingMs <= 0L) readyRemainingMs = readyDurationMs
        var prev = withFrameMillis { it }
        while (readyRemainingMs > 0L) {
            val now = withFrameMillis { it }
            readyRemainingMs = advanceReadyMs(readyRemainingMs, now - prev, latestHint)
            prev = now
        }
        latestOnReady?.invoke() ?: viewModel.start()
    }
    LaunchedEffect(viewModel) { viewModel.finished.collect { latestOnFinished(it) } }
    BackgroundMusic(playing = state.phase == ExercisePhase.PLAYING || state.phase == ExercisePhase.REST)

    ExerciseLayout(
        chart = viewModel.chart,
        state = state,
        progress = beatProgress(state, viewModel.totalBeats),
        onStop = {
            if (state.phase == ExercisePhase.READY) onCancelReady() else onStopPlaying?.invoke() ?: viewModel.finish()
        },
        modifier = modifier,
        framingHint = framingHint,
        readyRemainingMs = readyRemainingMs,
        cameraContent = cameraContent,
        readyWaitingMessage = readyWaitingMessage,
        hud = hud,
        showCombo = showCombo,
        // 하단 "나"는 카메라 좌표 대신 채보를 따라 하는 자세로 그린다(인식이 흔들리거나 몸이 잘려도 자연스럽게).
        poseFrames = poseFrames?.let { viewModel.followFrames },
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
    framingHint: FramingHint = FramingHint.OK,
    readyRemainingMs: Long = DEFAULT_READY_MS,
    cameraContent: @Composable (Modifier) -> Unit = { CameraPlaceholder(it) },
    readyWaitingMessage: String? = null,
    hud: @Composable (Modifier) -> Unit = {},
    showCombo: Boolean = true,
    poseFrames: Flow<PoseFrame>? = null,
) {
    val poseMap = remember { TARGET_POSES.associateBy { it.id } }
    val isRest = state.phase == ExercisePhase.REST
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Box(Modifier.fillMaxWidth().weight(0.45f)) {
            cameraContent(Modifier.fillMaxSize())
            if (isRest) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.22f)))
            if (state.phase == ExercisePhase.READY) ReadyOverlay(readyRemainingMs, framingHint, message = readyWaitingMessage)
            TopBar(progress, isRest, onStop, Modifier.align(Alignment.TopCenter))
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        Column(Modifier.fillMaxWidth().weight(0.55f)) {
            // 자세 비교가 있으면 채보는 위 30%로 올리고, 아래 70%에 모범 자세와 내 자세를 겹쳐 그린다.
            Box(Modifier.fillMaxWidth().weight(if (poseFrames == null) 1f else 0.3f)) {
                ChartLane(
                    chart = chart,
                    state = state,
                    modifier = Modifier.fillMaxSize(),
                    poseBones = { id -> poseMap[id]?.boneDirections },
                )
                if (poseFrames == null) {
                    BeatGradeHeader(chart, state, Modifier.align(Alignment.TopCenter), showCombo)
                    hud(Modifier.align(Alignment.BottomCenter))
                }
            }
            if (poseFrames != null) Column(Modifier.fillMaxWidth().weight(0.7f).background(MaterialTheme.colorScheme.surface)) {
                val (poseId, now) = comparePose(chart, state) ?: (null to false)
                val bones = poseId?.let { poseMap[it]?.boneDirections ?: defaultBones(it) }
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    PoseComparePanel(poseFrames, bones, now, Modifier.fillMaxSize())
                    BeatGradeHeader(chart, state, Modifier.align(Alignment.TopCenter), showCombo)
                }
                hud(Modifier)
            }
        }
    }
}

/** 휴식 중에는 판정 등급보다 남은 휴식 박자를 우선 표시한다. */
@Composable
private fun BeatGradeHeader(chart: Chart, state: ExerciseState, modifier: Modifier = Modifier, showCombo: Boolean = true) {
    val segments = remember(chart.items) { groupSegments(chart.items) }
    val rest = remember(segments, state) { restStatusOf(segments, state) }
    val inSession = state.phase != ExercisePhase.READY && state.phase != ExercisePhase.FINISHED
    var lastShownBeat by rememberSaveable(state.startedAtMs) { mutableIntStateOf(-1) }
    val initial = state.lastResult?.takeIf { state.phase == ExercisePhase.PLAYING && it.beatIndex != lastShownBeat }
    var shownResult by remember(state.startedAtMs) { mutableStateOf(initial) }
    val pop = remember { Animatable(1f) }
    LaunchedEffect(state.lastResult) {
        val res = state.lastResult ?: return@LaunchedEffect
        if (res.beatIndex == lastShownBeat) {
            shownResult = null
            return@LaunchedEffect
        }
        lastShownBeat = res.beatIndex
        if (state.phase != ExercisePhase.PLAYING) {
            shownResult = null
            return@LaunchedEffect
        }
        shownResult = res
        pop.snapTo(1.16f)
        pop.animateTo(1f, tween(180))
        delay(570)
        if (shownResult == res) shownResult = null
    }
    LaunchedEffect(state.phase) {
        if (state.phase != ExercisePhase.PLAYING) shownResult = null
    }
    val visibleResult = shownResult?.takeIf { state.phase == ExercisePhase.PLAYING }
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        if (rest != null) {
            val tone = MaterialTheme.colorScheme.onSurfaceVariant
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("REST", color = tone, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    val shownDots = rest.totalBeats.coerceAtMost(8)
                    val filled = rest.filledDots(shownDots)
                    repeat(shownDots) { idx ->
                        val dotAlpha = if (idx < filled) 1f else 0.28f
                        Box(Modifier.size(7.dp).background(tone.copy(alpha = dotAlpha), CircleShape))
                    }
                    val unit = if (rest.remainingBeats == 1) "BEAT" else "BEATS"
                    Text("${rest.remainingBeats} $unit", color = tone, style = MaterialTheme.typography.labelMedium)
                }
            }
        } else if (visibleResult != null) {
            Text(
                text = visibleResult.grade.name,
                color = LocalGradeColors.current.of(visibleResult.grade),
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
        if (showCombo && inSession && state.combo > 0) {
            Text(
                text = "${state.combo} COMBO",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

/** 운동 진행률과 종료 버튼을 표시하고 휴식 구간에는 색을 바꾼다. */
@Composable
private fun TopBar(progress: Float, isRest: Boolean, onStop: () -> Unit, modifier: Modifier = Modifier) {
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
            color = if (isRest) Color.White.copy(alpha = 0.7f) else MaterialTheme.colorScheme.primary,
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
internal fun CameraPlaceholder(modifier: Modifier = Modifier) {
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
    combo = 3,
)

@Preview(name = "Light", widthDp = 360, heightDp = 780)
@Composable
private fun ExerciseLightPreview() = Prm_projectTheme(darkTheme = false) {
    val frames = flowOf(FakePoseSource().frameAt(2500))
    ExerciseLayout(FakeExerciseSession.DEFAULT_CHART, PreviewState, beatProgress(PreviewState, 11), onStop = {}, poseFrames = frames)
}

@Preview(name = "Dark", widthDp = 360, heightDp = 780)
@Composable
private fun ExerciseDarkPreview() = Prm_projectTheme(darkTheme = true) {
    ExerciseLayout(FakeExerciseSession.DEFAULT_CHART, PreviewState, beatProgress(PreviewState, 11), onStop = {})
}

private val PreviewRestState = ExerciseState.INITIAL.copy(
    phase = ExercisePhase.REST,
    startedAtMs = 1L,
    chartIndex = 2,
    beatIndex = 6,
    beatTimeMs = 6_200L,
    combo = 2,
)

/** 휴식 안내와 콤보 배치를 밝은 테마와 어두운 테마에서 확인한다. */
@Preview(name = "Rest Light", widthDp = 360, heightDp = 780)
@Preview(name = "Rest Dark", widthDp = 360, heightDp = 780, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ExerciseRestPreview() = Prm_projectTheme {
    ExerciseLayout(FakeExerciseSession.DEFAULT_CHART, PreviewRestState, beatProgress(PreviewRestState, 11), onStop = {})
}

@Preview(name = "Ready OK", widthDp = 360, heightDp = 780)
@Composable
private fun ExerciseReadyOkPreview() = Prm_projectTheme(darkTheme = false) {
    ExerciseLayout(FakeExerciseSession.DEFAULT_CHART, ExerciseState.INITIAL, 0f, onStop = {})
}

@Preview(name = "Ready Paused", widthDp = 360, heightDp = 780)
@Composable
private fun ExerciseReadyPausedPreview() = Prm_projectTheme(darkTheme = true) {
    ExerciseLayout(
        FakeExerciseSession.DEFAULT_CHART,
        ExerciseState.INITIAL,
        0f,
        onStop = {},
        framingHint = FramingHint.STEP_BACK,
        readyRemainingMs = 2_000L,
    )
}
