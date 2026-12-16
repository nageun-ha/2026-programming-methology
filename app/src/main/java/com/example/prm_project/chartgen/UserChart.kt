package com.example.prm_project.chartgen

import com.example.prm_project.judge.ChartOption
import com.example.prm_project.judge.TARGET_POSES
import com.example.prm_project.judge.TARGET_POSE_TOLERANCE_DEG
import com.example.prm_project.model.Bone
import com.example.prm_project.model.Chart
import com.example.prm_project.model.ChartItem
import com.example.prm_project.model.Joint
import com.example.prm_project.model.TargetPose
import kotlin.math.roundToInt
import kotlin.random.Random
import org.json.JSONArray
import org.json.JSONObject

/**
 * 영상으로 만든 내 채보. [poses]는 이 채보만 쓰는 새 자세이고, 기존 자세(squat 등)는 id로만 가리킨다.
 * 새 자세 id는 "채보id_번호"라 채보끼리 겹치지 않는다.
 *
 * @property shareCode 한 번 공유했으면 그 코드. 다시 공유할 때 같은 코드를 쓴다.
 */
data class UserChart(val id: String, val name: String, val chart: Chart, val poses: List<TargetPose>, val shareCode: String? = null) {
    val option: ChartOption get() = ChartOption(id, name, "영상으로 만든 내 채보") { chart }

    companion object {
        /** 자동 생성 결과의 새 자세 id를 "[id]_번호"로 바꿔 담는다. */
        fun from(id: String, name: String, generated: GeneratedChart): UserChart {
            val custom = generated.poses.filter { p -> TARGET_POSES.none { it.id == p.id } }
            val ids = custom.withIndex().associate { (i, p) -> p.id to "${id}_$i" }
            val items = generated.chart.items.map { if (it is ChartItem.Pose) it.copy(poseId = ids[it.poseId] ?: it.poseId) else it }
            val poses = custom.withIndex().map { (i, p) -> p.copy(id = "${id}_$i", name = "자세 ${i + 1}") }
            return UserChart(id, UserChartCodec.cleanName(name), generated.chart.copy(items = items), poses)
        }
    }
}

/**
 * [UserChart]를 JSON으로 적고 읽는다. 기기 저장과 공유(Firebase)가 같은 형식을 쓴다.
 *
 * `{"v":1,"name":"..","bpm":60,"items":["~:3","#0:1","squat:2"],"poses":[{"a":{"LEFT_ELBOW":90},"b":{..},"t":15}]}`
 * 항목은 "~:박"(휴식), "#자세번호:박"(이 채보의 새 자세), "기존자세id:박"이다. 받은 값은 믿지 않으므로 [decode]가
 * 범위를 모두 검사하고 하나라도 어긋나면 null이다.
 */
object UserChartCodec {
    const val NAME_MAX = 20
    const val MAX_ITEMS = 300
    const val MAX_POSES = 12
    // 추후 개선: 현재 이 상한은 받은 데이터 검증용인데, 생성기(generateChart)는 박 수·새 자세 수에 상한이 없다.
    //   17박 이상 버티는 자세·휴식이나 새 자세 13개 이상인 채보는 저장 후 다시 켜면 decode 에서 빠지고, 공유하면 받는 쪽에 "없는 코드"가 뜬다.
    //   계획: 생성 시점에 맞춘다 — 휴식은 16박 단위로 나누고, 자세 유지는 16박으로 자르고, 새 자세가 12개를 넘으면 만들기 화면에서 안내한다.
    const val MAX_BEATS = 16

    /** 공유 한 건의 최대 길이(자). 보안 규칙(database.rules.json의 charts)과 같은 값이어야 한다. */
    const val MAX_JSON = 8000

    /** 내 채보 id의 앞부분. 루틴 공유 때 이것으로 내 채보를 알아본다. */
    const val ID_PREFIX = "my_"

    /** "my_" + 소문자 6자. 루틴 공유 규칙([a-z_])에도 맞는다. */
    fun newId(random: Random = Random.Default): String = ID_PREFIX + String(CharArray(6) { 'a' + random.nextInt(26) })

    fun cleanName(name: String): String = name.replace(Regex("\\s+"), " ").trim().take(NAME_MAX)

    fun encode(c: UserChart): JSONObject {
        val index = c.poses.withIndex().associate { (i, p) -> p.id to i }
        val items = c.chart.items.map { item ->
            when (item) {
                is ChartItem.Rest -> "~:${item.beats}"
                is ChartItem.Pose -> "${index[item.poseId]?.let { "#$it" } ?: item.poseId}:${item.beats}"
            }
        }
        val poses = c.poses.map { p ->
            JSONObject()
                .put("a", JSONObject(p.targetAngles.entries.associate { (j, v) -> j.name to round1(v) }))
                .put("b", JSONObject(p.boneDirections.entries.associate { (b, v) -> b.name to round1(v) }))
                .put("t", round1(p.toleranceDeg))
        }
        return JSONObject().put("v", 1).put("name", c.name).put("bpm", c.chart.bpm)
            .put("items", JSONArray(items)).put("poses", JSONArray(poses))
    }

    /** [encode]의 반대. [id]는 이 기기에서 쓸 채보 id다(받은 채보는 새로 정한다). 형식·범위가 하나라도 어긋나면 null. */
    fun decode(id: String, json: JSONObject, shareCode: String? = null): UserChart? = runCatching {
        require(json.getInt("v") == 1)
        val name = cleanName(json.getString("name")).ifEmpty { return null }
        val bpm = json.getInt("bpm").also { require(it in 30..200) }
        val poseArray = json.getJSONArray("poses").also { require(it.length() <= MAX_POSES) }
        val poses = (0 until poseArray.length()).map { i ->
            val p = poseArray.getJSONObject(i)
            val angles = p.getJSONObject("a").let { a -> a.keys().asSequence().associate { Joint.valueOf(it) to a.getDouble(it).toFloat() } }
            require(angles.isNotEmpty() && angles.values.all { it in 0f..180f })
            val bones = p.getJSONObject("b").let { b -> b.keys().asSequence().associate { Bone.valueOf(it) to b.getDouble(it).toFloat() } }
            require(bones.values.all { it in -360f..360f })
            val tolerance = p.optDouble("t", TARGET_POSE_TOLERANCE_DEG.toDouble()).toFloat().also { require(it in 5f..45f) }
            TargetPose("${id}_$i", "자세 ${i + 1}", angles, tolerance, boneDirections = bones)
        }
        val itemArray = json.getJSONArray("items").also { require(it.length() in 1..MAX_ITEMS) }
        val items = (0 until itemArray.length()).map { i ->
            val (ref, beatText) = itemArray.getString(i).split(':').also { require(it.size == 2) }
            val beats = beatText.toInt().also { require(it in 1..MAX_BEATS) }
            when {
                ref == "~" -> ChartItem.Rest(beats)
                ref.startsWith("#") -> ChartItem.Pose(poses[ref.drop(1).toInt()].id, beats)
                else -> ChartItem.Pose(TARGET_POSES.first { it.id == ref }.id, beats)
            }
        }
        require(items.any { it is ChartItem.Pose })
        UserChart(id, name, Chart(bpm, items), poses, shareCode)
    }.getOrNull()

    /** 기기에 저장할 목록. 채보마다 [encode]에 "id"와 "code"(공유 코드)를 더한다. */
    fun encodeAll(charts: List<UserChart>): String = JSONArray(charts.map { c ->
        encode(c).put("id", c.id).apply { c.shareCode?.let { put("code", it) } }
    }).toString()

    /** [encodeAll]의 반대. 깨진 항목은 버린다. */
    fun decodeAll(text: String?): List<UserChart> = runCatching {
        val array = JSONArray(text ?: return emptyList())
        (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("id").takeIf { it.startsWith(ID_PREFIX) } ?: return@mapNotNull null
            decode(id, o, o.optString("code").ifEmpty { null })
        }
    }.getOrDefault(emptyList())

    private fun round1(v: Float): Double = (v * 10).roundToInt() / 10.0
}
