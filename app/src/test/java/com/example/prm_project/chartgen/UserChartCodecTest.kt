package com.example.prm_project.chartgen

import com.example.prm_project.model.Bone
import com.example.prm_project.model.Chart
import com.example.prm_project.model.ChartItem
import com.example.prm_project.model.Joint
import com.example.prm_project.model.TargetPose
import com.example.prm_project.routine.Routine
import com.example.prm_project.routine.RoutineCodes
import java.io.File
import kotlin.random.Random
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UserChartCodecTest {
    private val down = TargetPose("custom_my_abcdef_1", "자세 1", mapOf(Joint.LEFT_ELBOW to 90f), 15f, boneDirections = mapOf(Bone.TORSO to -90f))
    private val generated = GeneratedChart(
        Chart(60, listOf(ChartItem.Rest(3), ChartItem.Pose(down.id, 1), ChartItem.Pose("squat", 2), ChartItem.Pose(down.id, 1))),
        listOf(down),
    )
    private val chart = UserChart.from("my_abcdef", "  팔굽혀\n펴기  ", generated)

    @Test
    fun `생성 결과의 새 자세 id를 채보 id 기준으로 바꾸고 기존 자세는 그대로 둔다`() {
        assertEquals("팔굽혀 펴기", chart.name)
        assertEquals(listOf("my_abcdef_0"), chart.poses.map { it.id })
        assertEquals(listOf("my_abcdef_0", "squat", "my_abcdef_0"), chart.chart.items.filterIsInstance<ChartItem.Pose>().map { it.poseId })
    }

    @Test
    fun `저장 형식은 왕복해도 같다`() {
        val withCode = chart.copy(shareCode = "ABC234")
        assertEquals(listOf(withCode), UserChartCodec.decodeAll(UserChartCodec.encodeAll(listOf(withCode))))
        assertEquals(chart, UserChartCodec.decode(chart.id, UserChartCodec.encode(chart)))
        assertEquals(emptyList<UserChart>(), UserChartCodec.decodeAll("깨진 값"))
        assertEquals(emptyList<UserChart>(), UserChartCodec.decodeAll(null))
    }

    @Test
    fun `받은 값이 범위를 벗어나면 null이다`() {
        fun broken(edit: JSONObject.() -> Unit) = UserChartCodec.decode("my_zzzzzz", UserChartCodec.encode(chart).apply(edit))
        assertNull(broken { getJSONArray("poses").getJSONObject(0).getJSONObject("a").put("LEFT_ELBOW", 200) })
        assertNull(broken { getJSONArray("poses").getJSONObject(0).getJSONObject("a").put("NECK", 90) }) // 없는 관절
        assertNull(broken { getJSONArray("items").put("#5:1") }) // 없는 자세 번호
        assertNull(broken { getJSONArray("items").put("unknown:1") }) // 없는 기존 자세
        assertNull(broken { getJSONArray("items").put("~:99") })
        assertNull(broken { put("bpm", 1000) })
        assertNull(broken { put("name", "  ") })
    }

    @Test
    fun `가장 큰 채보도 공유 한도 안에 들어간다`() {
        val angles = Joint.entries.take(8).associateWith { 179.9f }
        val bones = Bone.entries.associateWith { -359.9f }
        val poses = List(UserChartCodec.MAX_POSES) { TargetPose("my_abcdef_$it", "", angles, 45f, boneDirections = bones) }
        val items = List(UserChartCodec.MAX_ITEMS) { ChartItem.Pose("my_abcdef_${it % poses.size}", UserChartCodec.MAX_BEATS) }
        val big = UserChart("my_abcdef", "가".repeat(UserChartCodec.NAME_MAX), Chart(200, items), poses)
        val length = UserChartCodec.encode(big).toString().length
        assertTrue("$length", length <= UserChartCodec.MAX_JSON)
    }

    @Test
    fun `보안 규칙의 charts 검사가 앱 형식과 맞는다`() {
        val rules = JSONObject(File("../database.rules.json").readText()).getJSONObject("rules").getJSONObject("charts").getJSONObject("\$code")
        val write = rules.getString(".write")
        val codePattern = Regex(write.substringAfter("matches(/").substringBefore("/)"))
        repeat(50) { assertTrue(codePattern.matches(RoutineCodes.new(Random(it)))) }
        assertTrue(rules.getString(".validate").contains("['name', 'data', 'owner', 'createdAt']"))
        assertTrue(rules.getJSONObject("name").getString(".validate").contains("length <= ${UserChartCodec.NAME_MAX}"))
        val data = rules.getJSONObject("data").getString(".validate")
        assertTrue(data.contains("length <= ${UserChartCodec.MAX_JSON}"))
        val encoded = UserChartCodec.encode(chart).toString()
        assertTrue(encoded.startsWith("{") && encoded.contains("\"v\":1"))

        // 루틴의 채보 목록: 기본 채보 id, 내 채보 id, 내 채보 자리 "code:코드"를 10개까지 받는다.
        val routines = JSONObject(File("../database.rules.json").readText()).getJSONObject("rules").getJSONObject("routines").getJSONObject("\$code")
        assertEquals(write, routines.getString(".write")) // 루틴·채보 코드 형식이 같다(한 입력창에서 받음)
        val charts = Regex(routines.getJSONObject("charts").getString(".validate").substringAfter("matches(/").substringBefore("/)"))
        val code = Routine.CODE_PREFIX + RoutineCodes.new(Random(1))
        assertTrue(charts.matches(listOf("demo", code, UserChartCodec.newId(Random(2))).joinToString(",")))
        assertTrue(charts.matches(List(Routine.MAX_STEPS) { code }.joinToString(",")))
        assertFalse(charts.matches(List(Routine.MAX_STEPS + 1) { code }.joinToString(",")))
        assertFalse(charts.matches("code:abc234"))
        assertFalse(charts.matches("code:ABC23"))
    }
}
