package com.example.prm_project.judge

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.prm_project.chartgen.UserChart
import com.example.prm_project.model.Chart
import com.example.prm_project.model.ChartItem
import com.example.prm_project.model.TargetPose
import kotlin.random.Random

/**
 * 운동 시작 때 고를 수 있는 채보 하나.
 *
 * @property id 화면 이동 인자로 쓴다. 바꾸지 않는다.
 * @property build [seed]로 채보를 만든다. 고정 채보는 [seed]를 쓰지 않고, [CHART_SHUFFLE]은 운동마다 다른 seed로
 *   순서를 섞는다. 같은 seed면 같은 채보라 화면을 돌려도 채보가 바뀌지 않는다.
 */
data class ChartOption(val id: String, val title: String, val description: String, val build: (seed: Long) -> Chart)

const val CHART_SHUFFLE = "shuffle"

/** 고를 수 있는 채보 목록. 첫 번째가 기본이다. */
val CHART_OPTIONS: List<ChartOption> = listOf(
    ChartOption("demo", "기본", "네 자세를 차례로 두 세트 해요") { DEMO_CHART },
    ChartOption("lower_body", "하체 집중", "옆으로 선 채 스쿼트·앞굽이·무릎 들기를 번갈아 해요") { LOWER_BODY_CHART },
    ChartOption("tempo", "빠른 템포", "조금 빠른 박자로 짧게 자주 바꿔요") { TEMPO_CHART },
    ChartOption(CHART_SHUFFLE, "무작위 섞기", "할 때마다 자세 순서와 길이가 바뀌어요", ::shuffledChart),
)

/**
 * 영상으로 만든 내 채보. 앱이 켜질 때(MainActivity) 기기 저장소에서 읽고, 만들기·가져오기·삭제 때 바꾼다.
 * 채보 선택·루틴·판정이 모두 [chartOption]·[allPoses]로 찾으므로 여기에 있어야 운동할 수 있다.
 */
var userCharts: List<UserChart> by mutableStateOf(emptyList())

/** 기본 채보와 내 채보. 대결은 상대 기기에 내 채보가 없으므로 [CHART_OPTIONS]만 쓴다. */
fun allChartOptions(): List<ChartOption> = CHART_OPTIONS + userCharts.map { it.option }

/** 판정·그림에 쓰는 모든 자세(기본 자세 + 내 채보의 새 자세). */
fun allPoses(): Map<String, TargetPose> = (TARGET_POSES + userCharts.flatMap { it.poses }).associateBy { it.id }

/** [id]의 채보 선택지(내 채보 포함). 없으면 기본 채보다. */
fun chartOption(id: String?): ChartOption = allChartOptions().firstOrNull { it.id == id } ?: CHART_OPTIONS.first()

/**
 * 고른 채보와 무작위 seed. 대결 방에 [encode]한 값을 저장해 두 사람이 같은 채보를 만든다.
 * 무작위 섞기도 seed가 같으면 같은 순서라 두 사람에게 똑같이 나온다.
 */
data class ChartPick(val id: String, val seed: Long = 0L) {
    val option: ChartOption get() = chartOption(id)

    fun chart(): Chart = option.build(seed)

    fun encode(): String = "$id:$seed"

    companion object {
        val DEFAULT = ChartPick(CHART_OPTIONS.first().id)

        /** [id] 채보를 새 seed로 고른다. */
        fun random(id: String) = ChartPick(chartOption(id).id, Random.nextLong())

        /** [encode]의 반대. 없거나 모르는 값이면 기본 채보다(채보를 저장하지 않은 방). */
        fun decode(text: String?): ChartPick {
            val id = text?.substringBefore(':') ?: return DEFAULT
            val seed = text.substringAfter(':', "").toLongOrNull() ?: 0L
            return if (CHART_OPTIONS.any { it.id == id }) ChartPick(id, seed) else DEFAULT
        }
    }
}

/** 정면으로 서는 자세. 나머지는 옆으로 서므로, 둘 사이를 오가면 몸을 돌릴 휴식을 더 준다. */
private val FRONT_POSES = setOf("jumping_jack")

/** 옆으로 선 자세만 써서 몸을 돌리지 않는다. 휴식이 1박이라 쉬지 않고 이어진다. 약 44초. */
private val LOWER_BODY_CHART = sequence(
    bpm = 60,
    poses = listOf("squat" to 4, "lunge" to 4, "high_knee" to 3, "squat" to 4, "high_knee" to 3, "lunge" to 4, "squat" to 4, "lunge" to 4, "high_knee" to 3),
)

/** BPM 80에 자세를 2~3박만 유지한다. 약 36초. */
private val TEMPO_CHART = sequence(
    bpm = 80,
    poses = listOf(
        "squat" to 3, "lunge" to 2, "high_knee" to 2, "jumping_jack" to 3, "jumping_jack" to 2,
        "squat" to 2, "high_knee" to 3, "lunge" to 3, "jumping_jack" to 3, "squat" to 3, "high_knee" to 2, "lunge" to 2,
    ),
)

/** 네 자세를 세 번씩 섞고 3~4박씩 유지한다. 세트 경계에서 같은 자세가 연달아 나오지 않게 한다. 약 1분. */
fun shuffledChart(seed: Long): Chart {
    val random = Random(seed)
    val ids = TARGET_POSES.map { it.id }
    val order = mutableListOf<String>()
    repeat(3) {
        var round = ids.shuffled(random)
        if (round.first() == order.lastOrNull()) round = round.drop(1) + round.first() // 앞 세트 마지막과 겹치지 않게
        order += round
    }
    return sequence(bpm = 60, poses = order.map { it to random.nextInt(3, 5) })
}

/**
 * 처음에 3박 쉬고 [poses]를 차례로 놓는다. 자세 사이 휴식은 같은 방향이면 1박, 정면·옆을 오가면 2박이다.
 * 휴식이 있어야 ChartLane에서 자세마다 따로 보인다.
 */
private fun sequence(bpm: Int, poses: List<Pair<String, Int>>): Chart {
    val items = mutableListOf<ChartItem>(ChartItem.Rest(3))
    poses.forEachIndexed { index, (id, beats) ->
        if (index > 0) {
            val turn = (id in FRONT_POSES) != (poses[index - 1].first in FRONT_POSES)
            items += ChartItem.Rest(if (turn) 2 else 1)
        }
        items += ChartItem.Pose(id, beats)
    }
    return Chart(bpm, items)
}

/** 채보 길이(초). */
fun Chart.seconds(): Int = items.sumOf { it.beats } * 60 / bpm
