package com.example.prm_project.judge

import com.example.prm_project.model.Chart
import com.example.prm_project.model.ChartItem

/**
 * 통합 데모(#36)용 채보. [TARGET_POSES]의 4개 자세를 2세트 한다. 47박, 약 47초에 판정 30번이다.
 *
 * - BPM 60: 1박이 1초라 시연 때 설명하기 쉽다. 판정은 자세 유지 여부를 보므로 빠를 필요가 없다.
 * - 처음 휴식 3박: 카메라 앞에 설 시간.
 * - 자세는 4박씩 유지한다. 무릎 들기만 한 발로 버티는 자세라 3박이다.
 * - 자세 사이·세트 사이 휴식 2박: 팔벌려뛰기만 정면이고 나머지는 옆으로 서서, 몸을 돌릴 시간이 필요하다.
 * - 자세 사이에 휴식이 있어 ChartLane에서는 자세마다 롱노트 하나로 보인다.
 */
val DEMO_CHART: Chart = Chart(
    bpm = 60,
    items = listOf(ChartItem.Rest(3)) + demoSet() + ChartItem.Rest(2) + demoSet(),
)

/** 스쿼트 → 앞굽이 → 팔벌려뛰기 → 무릎 들기 한 세트. 옆으로 서는 자세 둘을 먼저 한다. */
private fun demoSet(): List<ChartItem> = listOf(
    ChartItem.Pose("squat", 4),
    ChartItem.Rest(2),
    ChartItem.Pose("lunge", 4),
    ChartItem.Rest(2),
    ChartItem.Pose("jumping_jack", 4),
    ChartItem.Rest(2),
    ChartItem.Pose("high_knee", 3),
)
