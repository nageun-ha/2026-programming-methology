package com.example.prm_project.ui.battle

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.example.prm_project.clip.ClipOpponent
import com.example.prm_project.ui.result.ClipActions
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.example.prm_project.BuildConfig
import com.example.prm_project.battle.BattlePhase
import com.example.prm_project.battle.CancelReason
import com.example.prm_project.battle.BattleState
import com.example.prm_project.battle.OpponentPose
import com.example.prm_project.data.RecordRepository
import com.example.prm_project.judge.ChartPick
import com.example.prm_project.judge.FakeExerciseSession
import com.example.prm_project.judge.FramingHint
import com.example.prm_project.model.Chart
import com.example.prm_project.model.ExerciseRecord
import com.example.prm_project.model.PoseFrame
import com.example.prm_project.pose.FakePoseSource
import com.example.prm_project.ui.exercise.CameraPlaceholder
import com.example.prm_project.ui.exercise.ChartSelectScreen
import com.example.prm_project.ui.exercise.ExerciseScreen
import com.example.prm_project.ui.exercise.ExerciseViewModel
import com.example.prm_project.ui.navigation.WorkoutNavigationState
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * 실제 카메라 판정으로 대결 운동 화면을 그려 주는 쪽. 권한을 확인하고 운동 ViewModel 팩토리, 자세 안내,
 * 자세 프레임, 카메라 화면을 [render]에 넘긴다. 대결 보정값(허용 오차 보정 0)은 구현하는 쪽이 적용한다.
 * 자세 프레임은 상대에게 보낼 내 자세다.
 */
typealias BattleCameraContent = @Composable (
    chart: Chart,
    render: @Composable (
        factory: ViewModelProvider.Factory,
        framingHint: FramingHint,
        frames: Flow<PoseFrame>,
        camera: @Composable (Modifier) -> Unit,
    ) -> Unit,
) -> Unit

const val BATTLE_ROUTE = "battle"
private const val PLAY_ROUTE = "battle/play/{workoutId}"
private const val RESULT_ROUTE = "battle/result"
private const val CREATE_ROUTE = "battle/create"
private const val JOIN_ROUTE = "battle/join"

/** 채보 선택. next는 고른 뒤 갈 곳이다(ai: AI 대결, create: 방 만들기). */
private const val CHART_ROUTE = "battle/chart/{next}"

private val PRE_START = setOf(BattlePhase.COUNTDOWN, BattlePhase.WAITING_START)
private val IN_EXERCISE = PRE_START + BattlePhase.PLAYING

/** 대결 시작, 운동, 결과 경로. */
fun NavGraphBuilder.battleRoutes(
    nav: NavController,
    battle: BattleViewModel,
    workouts: WorkoutNavigationState,
    repository: RecordRepository,
    camera: BattleCameraContent,
    home: () -> Unit,
) {
    val startAi = {
        val workoutId = battle.startAiMatch()
        nav.navigate("battle/play/$workoutId") { popUpTo(BATTLE_ROUTE) }
    }
    val canStart = { !workouts.saving && !workouts.saveFailed }

    composable(BATTLE_ROUTE) {
        val atLobby = { nav.currentDestination?.route == BATTLE_ROUTE }
        BattleLobby(
            startEnabled = canStart(),
            onAiMatch = { if (canStart() && atLobby()) nav.navigate("battle/chart/ai") { launchSingleTop = true } },
            onCreateRoom = { if (canStart() && atLobby()) nav.navigate("battle/chart/create") { launchSingleTop = true } },
            onJoinRoom = { if (canStart() && atLobby()) nav.navigate(JOIN_ROUTE) { launchSingleTop = true } },
            onHome = home,
            showDebug = BuildConfig.DEBUG,
            useFakeExercise = battle.useFakeExercise,
            onUseFakeExercise = { battle.useFakeExercise = it },
            gradeOrder = battle.fakeGradeOrder,
            onGradeOrder = { battle.fakeGradeOrder = it },
        )
    }

    composable(CHART_ROUTE) { entry ->
        val toAi = entry.arguments?.getString("next") == "ai"
        val atChart = { nav.currentBackStackEntry === entry }
        ChartSelectScreen(
            onSelect = { id ->
                if (canStart() && atChart()) {
                    // 고를 때마다 새 seed라 무작위 섞기는 대결마다 순서가 바뀐다. 손님은 방에 저장된 같은 seed를 쓴다.
                    battle.chartPick = ChartPick.random(id)
                    if (toAi) startAi() else nav.navigate(CREATE_ROUTE) { popUpTo(BATTLE_ROUTE) }
                }
            },
            onBack = { nav.popBackStack(BATTLE_ROUTE, inclusive = false) },
            title = if (toAi) "AI와 대결" else "방 만들기",
            backLabel = "뒤로",
        )
    }

    composable(CREATE_ROUTE) {
        val hosting = battle.hosting
        val toLobby = { battle.lobbyError = null; nav.popBackStack(BATTLE_ROUTE, inclusive = false); Unit }
        OnMatchStarted(battle, nav)
        if (hosting != null) {
            val cancel = { battle.cancelHosting(); toLobby() }
            BackHandler(onBack = cancel)
            RoomWaitingScreen(hosting.name, hosting.password, onCancel = cancel)
        } else {
            RoomForm(battle, "방 만들기", "만들기", onCancel = toLobby, onSubmit = battle::createRoom)
        }
    }

    composable(JOIN_ROUTE) {
        OnMatchStarted(battle, nav)
        RoomForm(
            battle,
            "방 들어가기",
            "입장",
            onCancel = { battle.lobbyError = null; nav.popBackStack(BATTLE_ROUTE, inclusive = false) },
            onSubmit = battle::joinRoom,
        )
    }

    composable(PLAY_ROUTE) { entry ->
        val workoutId = checkNotNull(entry.arguments?.getString("workoutId"))
        val match = battle.match
        // 강제 종료 뒤 복원됐거나 이미 끝난 대결이면 이어 하지 않고 홈으로 간다.
        // 다른 화면으로 넘어가는 중에 대결을 정리한 경우에는 홈으로 보내지 않는다.
        if (match == null || match.workoutId != workoutId) {
            LaunchedEffect(Unit) { if (nav.currentBackStackEntry === entry) home() }
            return@composable
        }
        val ready = produceState(false, entry, workouts, repository) {
            workouts.start(workoutId, repository)
            value = true
        }.value
        if (!ready) return@composable
        val state by match.driver.state.collectAsStateWithLifecycle()
        val opponentName = if (match.isAi) "AI" else "상대"
        var confirmExit by rememberSaveable { mutableStateOf(false) }
        BackgroundEffect(battle::onBackground)
        BackHandler { if (state.phase !in TERMINAL) confirmExit = true }

        val leave = {
            confirmExit = false
            battle.leave()
            if (workouts.saveFailed) workouts.discardFailedRecord() else workouts.leave(workoutId)
            battle.endMatch()
            home()
        }
        if (confirmExit && state.phase !in TERMINAL) ExitDialog(state.phase, workouts.saveFailed, leave) { confirmExit = false }

        val onFinished = { record: ExerciseRecord ->
            if (battle.saveRecord) workouts.finish(workoutId, record) else workouts.leave(workoutId)
            battle.markRecordHandled()
        }
        val handled = battle.recordHandled || !battle.exerciseStartRequested
        LaunchedEffect(state.phase, handled) {
            if (handled && (state.phase == BattlePhase.DECIDED || state.phase == BattlePhase.UNCONFIRMED)) {
                nav.navigate(RESULT_ROUTE) { popUpTo(PLAY_ROUTE) { inclusive = true } }
            }
        }
        if (state.phase == BattlePhase.CANCELLED) {
            // 시작 전에 손님이 나가면 방장은 같은 이름으로 방을 다시 만들고, 방이 사라지면 손님은 홈으로 간다.
            val recreate = !match.isAi && match.connection.isHost && state.cancelReason == CancelReason.OPPONENT_LEFT
            AlertDialog(
                onDismissRequest = {},
                title = { Text("대결이 취소됐어요") },
                text = {
                    Text(
                        if (recreate) "상대가 나갔어요. 같은 이름과 비밀번호로 방을 다시 만들어요."
                        else if (state.cancelReason == CancelReason.OPPONENT_LEFT) "상대가 나갔어요."
                        else "방장이 나가 방이 닫혔어요.",
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        if (recreate) {
                            workouts.leave(workoutId)
                            battle.recreateRoom()
                            nav.navigate(CREATE_ROUTE) { popUpTo(BATTLE_ROUTE) }
                        } else {
                            workouts.leave(workoutId)
                            battle.endMatch()
                            home()
                        }
                    }) { Text("확인") }
                },
            )
        }

        // 운동 기록을 넘겨받을 때까지는 승패가 정해졌어도 운동 화면을 둔다. 운동 ViewModel이 기록을 내보내야 한다.
        val exercising = !battle.recordHandled &&
            (state.phase in IN_EXERCISE || battle.exerciseStartRequested) &&
            state.phase != BattlePhase.LEFT && state.phase != BattlePhase.CANCELLED
        if (exercising && !workouts.saving && !workouts.saveFailed && workouts.result == null) {
            val exerciseContent: @Composable (ViewModelProvider.Factory, FramingHint, Flow<PoseFrame>, (@Composable (Modifier) -> Unit)) -> Unit =
                { factory, framing, frames, cameraView ->
                    BattleExercise(
                        battle, state, opponentName, match.connection.opponentPose, factory, framing, frames, cameraView,
                        onFinished, { confirmExit = true }, confirmExit,
                    )
                }
            if (BuildConfig.DEBUG && match.useFakeExercise) {
                val cycle = match.gradeOrder.cycle
                val factory = remember(match) {
                    ExerciseViewModel.factory(match.chart) { scope, chart ->
                        FakeExerciseSession(scope, chart = chart, gradeCycle = cycle)
                    }
                }
                // 카메라가 없으니 가짜 자세 시나리오를 상대에게 보낸다.
                val frames = remember(match) { FakePoseSource().frames }
                exerciseContent(factory, FramingHint.OK, frames) { CameraPlaceholder(it) }
            } else {
                camera(match.chart, exerciseContent)
            }
        } else {
            BattleWaiting(
                state = state,
                opponentName = opponentName,
                saving = workouts.saving,
                saveFailed = workouts.saveFailed,
                onRetrySave = workouts::retry,
                onLeave = { confirmExit = true },
            )
        }
    }

    composable(RESULT_ROUTE) { entry ->
        val match = battle.match
        if (match == null) {
            LaunchedEffect(Unit) { if (nav.currentBackStackEntry === entry) home() }
            return@composable
        }
        val state by match.driver.state.collectAsStateWithLifecycle()
        val finish = { battle.endMatch(); home() }
        BackHandler(onBack = finish)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            BattleResult(
            modifier = Modifier.weight(1f),
            state = state,
            opponentName = if (match.isAi) "AI" else "상대",
            saving = workouts.saving,
            saveFailed = workouts.saveFailed,
            onRetrySave = workouts::retry,
            rematchEnabled = canStart(),
            // 재대결은 새 방으로 한다. 온라인은 대결 시작 화면으로 돌아간다.
            onRematch = {
                if (canStart()) {
                    if (match.isAi) startAi()
                    else {
                        battle.endMatch()
                        nav.navigate(BATTLE_ROUTE) { popUpTo(BATTLE_ROUTE) { inclusive = true } }
                    }
                }
            },
            onHome = finish,
            showDebug = BuildConfig.DEBUG,
        )
        ClipActions()
        }
    }
}

private val TERMINAL = setOf(BattlePhase.DECIDED, BattlePhase.UNCONFIRMED, BattlePhase.LEFT, BattlePhase.CANCELLED)

/** 방 만들기·입장으로 대결이 시작되면 운동 화면으로 간다. */
@Composable
private fun OnMatchStarted(battle: BattleViewModel, nav: NavController) {
    val workoutId = battle.match?.workoutId
    LaunchedEffect(workoutId) {
        if (workoutId != null) nav.navigate("battle/play/$workoutId") { popUpTo(BATTLE_ROUTE) }
    }
}

/** 방 이름과 비밀번호 입력. 입력이 바뀌면 이전 오류를 지운다. */
@Composable
private fun RoomForm(
    battle: BattleViewModel,
    title: String,
    submitLabel: String,
    onCancel: () -> Unit,
    onSubmit: (String, String) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    // 추후 개선: 현재 방 만들기·입장 처리 중에는 이 핸들러가 꺼져 기본 뒤로가기로 나가지는데 요청은 계속 진행돼, 보이지 않는 방·대결이 남는다.
    //   계획: 처리 중 뒤로가기는 요청을 취소하고 만들어진 방을 지우도록(battle.leave) 처리한다.
    BackHandler(enabled = !battle.lobbyBusy, onBack = onCancel)
    RoomFormScreen(
        title = title,
        submitLabel = submitLabel,
        name = name,
        onNameChange = { name = it; battle.lobbyError = null },
        password = password,
        onPasswordChange = { password = it; battle.lobbyError = null },
        busy = battle.lobbyBusy,
        error = battle.lobbyError?.message,
        onSubmit = { onSubmit(name, password) },
        onCancel = onCancel,
        sharePose = battle.sharePose,
        onSharePoseChange = { battle.sharePose = it },
    )
}

/** 대결용 운동 화면. 운동 ViewModel을 직접 만들어 대결 ViewModel에 상태를 넘기고 시작·중단 명령을 적용한다. */
@Composable
private fun BattleExercise(
    battle: BattleViewModel,
    state: BattleState,
    opponentName: String,
    opponentPoses: StateFlow<OpponentPose>,
    factory: ViewModelProvider.Factory,
    framingHint: FramingHint,
    frames: Flow<PoseFrame>,
    cameraContent: @Composable (Modifier) -> Unit,
    onFinished: (ExerciseRecord) -> Unit,
    onExitRequest: () -> Unit,
    exitConfirmationVisible: Boolean,
) {
    val sessionKey = rememberSaveable { UUID.randomUUID().toString() }
    val exercise: ExerciseViewModel = viewModel(key = sessionKey, factory = factory)
    val opponentPose by opponentPoses.collectAsStateWithLifecycle()
    LaunchedEffect(exercise) { battle.attachExercise(exercise.state) }
    LaunchedEffect(frames) { battle.attachPoseFrames(frames) }
    LaunchedEffect(exercise, battle.exerciseStartRequested) { if (battle.exerciseStartRequested) exercise.start() }
    LaunchedEffect(exercise, battle.stopRequest) { if (battle.stopRequest != null) exercise.finish() }
    // 클립에도 상대 자세 창을 함께 녹화한다. 화면을 나가면 혼자 운동하기 클립에 남지 않게 비운다.
    LaunchedEffect(opponentPoses, opponentName) { opponentPoses.collect { ClipOpponent.update(opponentName, it) } }
    DisposableEffect(Unit) { onDispose { ClipOpponent.clear() } }
    Box(Modifier.fillMaxSize()) {
        ExerciseScreen(
            factory = factory,
            onFinished = onFinished,
            onCancelReady = onExitRequest,
            exitConfirmationVisible = exitConfirmationVisible,
            sessionKey = sessionKey,
            viewModel = exercise,
            framingHint = framingHint,
            cameraContent = cameraContent,
            onReady = battle::onCountdownDone,
            // 카운트다운이 끝난 뒤에는 회전해도 다시 세지 않는다.
            readyWaitingMessage = if (state.phase == BattlePhase.COUNTDOWN) null else "상대를 기다리는 중",
            onStopPlaying = onExitRequest,
            hud = { BattleHud(state, opponentName, it) },
            showCombo = false,
            poseFrames = frames,
        )
        OpponentPoseWindow(opponentPose, opponentName, Modifier.fillMaxSize())
    }
}

@Composable
private fun ExitDialog(phase: BattlePhase, discardsFailedRecord: Boolean, onLeave: () -> Unit, onDismiss: () -> Unit) {
    val (title, text) = when (phase) {
        in PRE_START -> "대결에서 나갈까요?" to "아직 시작 전이에요."
        BattlePhase.PLAYING -> "기권할까요?" to "기권하면 패배하고 이 운동 기록은 저장되지 않아요."
        else -> "나갈까요?" to "나가도 기권은 아니지만 결과는 볼 수 없어요."
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(if (discardsFailedRecord) "$text 저장하지 못한 기록도 버려져요." else text) },
        confirmButton = { TextButton(onClick = onLeave) { Text("나가기") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("계속하기") } },
    )
}

/** 앱이 백그라운드로 가거나 돌아오면 알린다. 화면 회전으로 멈추는 것은 백그라운드로 보지 않는다. */
@Composable
private fun BackgroundEffect(onBackground: (Boolean) -> Unit) {
    val activity = LocalActivity.current
    val owner = LocalLifecycleOwner.current
    val latest by rememberUpdatedState(onBackground)
    DisposableEffect(owner, activity) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> if (activity?.isChangingConfigurations != true) latest(true)
                Lifecycle.Event.ON_START -> latest(false)
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
}
