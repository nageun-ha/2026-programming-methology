package com.example.prm_project.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import com.example.prm_project.R
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.prm_project.data.RecordRepository
import com.example.prm_project.judge.chartOption
import com.example.prm_project.model.Chart
import com.example.prm_project.model.ExerciseRecord
import com.example.prm_project.ui.exercise.ChartSelectScreen
import com.example.prm_project.ui.battle.BATTLE_ROUTE
import com.example.prm_project.ui.battle.BattleCameraContent
import com.example.prm_project.ui.battle.BattleViewModel
import com.example.prm_project.ui.battle.battleRoutes
import com.example.prm_project.ui.result.ClipActions
import com.example.prm_project.ui.result.ExerciseResultScreen
import com.example.prm_project.ui.routine.RoutineEditScreen
import com.example.prm_project.ui.routine.RoutineSection
import com.example.prm_project.ui.routine.RoutineViewModel
import com.example.prm_project.ui.userchart.ChartCreateScreen
import com.example.prm_project.ui.userchart.UserChartSection
import com.example.prm_project.ui.userchart.UserChartViewModel
import java.util.UUID

private const val TITLE_ROUTE = "title"
private const val EXERCISE_ROUTE = "exercise/{workoutId}/{chartId}"
private const val ROUTINE_EDIT_ROUTE = "routine/new"
private const val CHART_CREATE_ROUTE = "chart/new"

/**
 * 홈, 채보 선택, 운동, 결과, 기록, 대결 화면을 연결한다. 운동, 기록, 대결 카메라 화면은 호출자가 제공한다.
 * [exercise]는 고른 채보로 운동한다. 무작위 채보는 운동 ID로 섞어 화면을 돌려도 같은 채보가 된다.
 */
@Composable
fun WorkoutNavigation(
    repository: RecordRepository,
    exercise: @Composable (Chart, (ExerciseRecord) -> Unit, () -> Unit, Boolean) -> Unit,
    records: @Composable () -> Unit,
    battleCamera: BattleCameraContent,
    modifier: Modifier = Modifier,
    state: WorkoutNavigationState = viewModel(),
    battle: BattleViewModel = viewModel(),
    routines: RoutineViewModel = viewModel(factory = RoutineViewModel.factory(LocalContext.current.applicationContext)),
    userChartModel: UserChartViewModel = viewModel(factory = UserChartViewModel.factory(LocalContext.current.applicationContext)),
) {
    val nav = rememberNavController()
    // 진행 중인 운동의 "운동ID/채보ID". 홈에 돌아오면 이 운동으로 다시 들어간다.
    var activeWorkoutId by rememberSaveable { mutableStateOf<String?>(null) }
    // 하고 있는 루틴의 id와 지금 몇 번째 채보인지. 루틴을 하지 않으면 null이다.
    var routineId by rememberSaveable { mutableStateOf<String?>(null) }
    var routineStep by rememberSaveable { mutableIntStateOf(0) }
    val home = { routineId = null; nav.popBackStack("home", inclusive = false); Unit }
    val canStart = { !state.saving && !state.saveFailed }
    /** [from] 화면을 닫고 [chartId] 채보로 새 운동을 시작한다. */
    val startChart = { chartId: String, from: String ->
        val path = "${UUID.randomUUID()}/$chartId"
        activeWorkoutId = path
        // 운동 탭(home)은 남겨 두어야 운동을 마친 뒤 돌아올 곳이 있다. 결과 화면에서 다음 루틴으로 갈 때는 결과를 닫는다.
        nav.navigate("exercise/$path") { popUpTo(from) { inclusive = from != "home" } }
    }
    val route = nav.currentBackStackEntryAsState().value?.destination?.route
    Column(modifier) {
    NavHost(nav, startDestination = TITLE_ROUTE, modifier = Modifier.weight(1f)) {
        composable(TITLE_ROUTE) {
            // 타이틀은 시작할 때 한 번만 보인다. 운동 탭으로 가면 이력에서 빼서 뒤로가기는 앱을 닫는다.
            TitleScreen(onStart = { nav.navigate("home") { popUpTo(TITLE_ROUTE) { inclusive = true } } })
        }
        // 운동 탭: 채보·루틴 선택. 하단 바의 첫 탭이자 "홈"으로 돌아오는 곳이다.
        composable("home") {
            LaunchedEffect(Unit) {
                activeWorkoutId?.let { nav.navigate("exercise/$it") { launchSingleTop = true } }
            }
            val atSelect = { nav.currentDestination?.route == "home" && canStart() }
            ChartSelectScreen(
                onSelect = { chartId ->
                    if (atSelect()) {
                        routineId = null
                        startChart(chartId, "home")
                    }
                },
                header = {
                    RoutineSection(
                        routines,
                        onStart = { routine ->
                            if (atSelect()) {
                                routineId = routine.id
                                routineStep = 0
                                startChart(routine.chartIds.first(), "home")
                            }
                        },
                        onCreate = { nav.navigate(ROUTINE_EDIT_ROUTE) { launchSingleTop = true } },
                        onCreateChart = { nav.navigate(CHART_CREATE_ROUTE) { launchSingleTop = true } },
                    )
                    UserChartSection(
                        userChartModel,
                        onStart = { chartId ->
                            if (atSelect()) {
                                routineId = null
                                startChart(chartId, "home")
                            }
                        },
                        onCreate = { nav.navigate(CHART_CREATE_ROUTE) { launchSingleTop = true } },
                    )
                    Text("채보 하나만 하기", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                },
            )
        }
        composable(CHART_CREATE_ROUTE) {
            // 추후 개선: 현재 "취소"·"저장"을 빠르게 두 번 누르면 popBackStack 이 home 까지 꺼내 빈 화면이 된다(루틴 저장은 두 번 추가).
            //   계획: 다른 버튼처럼 currentDestination 이 이 화면일 때만 처리하는 가드를 둔다(이 블록과 아래 ROUTINE_EDIT_ROUTE).
            ChartCreateScreen(userChartModel, onDone = { nav.popBackStack() })
        }
        composable(ROUTINE_EDIT_ROUTE) {
            RoutineEditScreen(
                onSave = { name, steps -> routines.add(name, steps); nav.popBackStack() },
                onCancel = { nav.popBackStack() },
            )
        }
        composable(EXERCISE_ROUTE) { entry ->
            val workoutId = checkNotNull(entry.arguments?.getString("workoutId"))
            val chartId = entry.arguments?.getString("chartId")
            val chart = remember(workoutId, chartId) { chartOption(chartId).build(workoutId.hashCode().toLong()) }
            val ready = produceState(false, entry, state, repository) {
                state.start(workoutId, repository)
                value = true
            }.value
            if (!ready) return@composable
            val discardingFailure = state.saveFailed
            // 회전 후에도 확인창을 유지하되, 저장 실패 여부가 바뀌면 새로 묻는다.
            var confirmDiscard by rememberSaveable(discardingFailure) { mutableStateOf(false) }
            BackHandler {
                if (!state.saving && state.result == null) confirmDiscard = true
            }
            if (confirmDiscard && !state.saving && state.result == null) {
                AlertDialog(
                    onDismissRequest = { confirmDiscard = false },
                    title = { Text(if (discardingFailure) "저장하지 않고 나갈까요?" else "운동을 그만할까요?") },
                    text = { Text("지금 나가면 이 운동 기록은 저장되지 않아요.") },
                    confirmButton = { TextButton(onClick = {
                        confirmDiscard = false
                        val canLeave = if (discardingFailure) state.discardFailedRecord()
                            else state.leave(workoutId)
                        if (canLeave) {
                            activeWorkoutId = null
                            home()
                        }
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
                    exercise(
                        chart,
                        { record -> state.finish(workoutId, record) },
                        { confirmDiscard = true },
                        confirmDiscard,
                    )
                }
            }
        }
        composable("result") { entry ->
            val record = state.result
            if (record == null) {
                // 루틴의 다음 운동으로 넘어가며 결과가 지워질 때는 이미 떠나는 화면이라 홈으로 보내지 않는다.
                LaunchedEffect(Unit) { if (nav.currentBackStackEntry === entry) home() }
            } else {
                Column {
                    ExerciseResultScreen(record, Modifier.weight(1f))
                    routines.find(routineId)?.let { routine ->
                        val next = routine.chartIds.getOrNull(routineStep + 1)
                        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (next == null) "'${routine.name}' 루틴을 모두 마쳤어요"
                                else "'${routine.name}' ${routineStep + 1}/${routine.chartIds.size} 완료",
                                Modifier.weight(1f),
                            )
                            if (next != null) Button(onClick = {
                                if (nav.currentDestination?.route == "result" && canStart()) {
                                    routineStep += 1
                                    startChart(next, "result")
                                }
                            }) { Text("다음: ${chartOption(next).title}") }
                        }
                    }
                    Row {
                        // 추후 개선: 현재 연타하면 기록 화면이 두 번 쌓인다. 계획: launchSingleTop = true.
                        TextButton(onClick = { nav.navigate("record") }) { Text("운동 기록") }
                        TextButton(onClick = home) { Text("홈") }
                        ClipActions()
                    }
                }
            }
        }
        battleRoutes(nav, battle, state, repository, battleCamera, home)
        composable("record") {
            Column {
                Text("운동 기록", Modifier.padding(start = 24.dp, top = 24.dp, end = 24.dp, bottom = 12.dp), style = MaterialTheme.typography.headlineSmall)
                Column(Modifier.weight(1f)) { records() }
            }
        }
    }
    // 최상위 세 화면에서만 하단 바를 보인다. 운동·채보 선택·대결 플레이·결과에서는 숨겨 카메라 화면을 가리지 않는다.
    if (route == "home" || route == BATTLE_ROUTE || route == "record") {
        NavigationBar {
            NavigationBarItem(
                selected = route == "home",
                onClick = home,
                icon = { NavIcon(route == "home", R.drawable.ic_nav_workout_filled, R.drawable.ic_nav_workout) },
                label = { Text("운동") },
            )
            NavigationBarItem(
                selected = route == BATTLE_ROUTE,
                onClick = { if (canStart()) nav.navigate(BATTLE_ROUTE) { popUpTo("home"); launchSingleTop = true } },
                enabled = canStart(),
                icon = { NavIcon(route == BATTLE_ROUTE, R.drawable.ic_nav_battle_filled, R.drawable.ic_nav_battle) },
                label = { Text("대결") },
            )
            NavigationBarItem(
                selected = route == "record",
                onClick = { nav.navigate("record") { popUpTo("home"); launchSingleTop = true } },
                enabled = !state.saving,
                icon = { NavIcon(route == "record", R.drawable.ic_nav_record_filled, R.drawable.ic_nav_record) },
                label = { Text("기록") },
            )
        }
    }
    }
}

/** 선택된 탭은 채운 아이콘, 나머지는 테두리 아이콘(Material 3 내비게이션 바). */
@Composable
private fun NavIcon(selected: Boolean, filled: Int, outlined: Int) =
    Icon(painterResource(if (selected) filled else outlined), contentDescription = null)
