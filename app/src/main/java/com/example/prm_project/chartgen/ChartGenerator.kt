package com.example.prm_project.chartgen

import com.example.prm_project.judge.GradeThresholds
import com.example.prm_project.judge.TARGET_POSES
import com.example.prm_project.judge.TARGET_POSE_TOLERANCE_DEG
import com.example.prm_project.judge.angles
import com.example.prm_project.judge.boneDirections
import com.example.prm_project.judge.matchRate
import com.example.prm_project.model.Bone
import com.example.prm_project.model.Chart
import com.example.prm_project.model.ChartItem
import com.example.prm_project.model.Joint
import com.example.prm_project.model.PoseFrame
import com.example.prm_project.model.TargetPose
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sign

/**
 * 자동 채보 기준값. 합성 데이터로 정한 추정값이라 실제 영상으로 조정한다.
 */
object ChartGenThresholds {
    /** 각도 잡음을 줄이는 이동 중앙값 창(프레임). */
    const val SMOOTH_WINDOW = 3

    /** 가장 빨리 움직이는 관절이 이보다 느리면 그 프레임은 멈춤(핵심 자세 후보)이다. */
    const val STILL_SPEED_DEG_PER_S = 30f

    /** 핵심 자세 사이 최소 간격. 이보다 가까운 멈춤 구간은 하나로 본다. */
    const val MIN_KEY_GAP_MS = 300L

    /** 핵심 자세가 군집 중심과 이보다 가까우면 같은 자세로 묶는다(공통 관절 중 최대 각도 차). */
    const val CLUSTER_DIST_DEG = 20f

    /** 다른 자세와 이만큼 이상 다른 관절만 새 자세의 판정 관절로 쓴다. */
    const val DISCRIMINATIVE_DEG = 30f

    /** 묶인 핵심 자세 중 이 비율 이상에서 잰 관절만 쓴다. */
    const val JOINT_COVERAGE = 0.8f

    /** 채보 앞에 두는 휴식(카메라 앞에 설 시간). */
    const val LEAD_IN_BEATS = 3

    /** 가장 크게 움직이는 관절이 자기 움직임 범위의 이 비율 이상 되돌아가면 그 꼭짓점을 꺾는 핵심 자세로 본다. */
    const val TURN_RATIO = 0.5f

    const val BPM = 60
}

/** 영상 한 프레임에서 잰 관절 각도와 가이드용 뼈 방향. */
data class AngleSample(val timeMs: Long, val angles: Map<Joint, Float>, val bones: Map<Bone, Float> = emptyMap())

/** 자동 생성한 채보와, 채보가 쓰는 자세(기존 자세 포함). */
data class GeneratedChart(val chart: Chart, val poses: List<TargetPose>)

fun List<PoseFrame>.toAngleSamples(): List<AngleSample> = map { AngleSample(it.timestampMs, angles(it), guideBones(it)) }

/** 팔다리 사슬(위쪽 뼈 to 아래쪽 뼈). 뿌리·가운데·끝 관절은 뼈의 from/to로 얻는다. */
private val LIMBS = listOf(
    Bone.LEFT_UPPER_ARM to Bone.LEFT_FOREARM, Bone.RIGHT_UPPER_ARM to Bone.RIGHT_FOREARM,
    Bone.LEFT_THIGH to Bone.LEFT_SHIN, Bone.RIGHT_THIGH to Bone.RIGHT_SHIN,
)

/**
 * 채보 그림용 뼈 방향. 측면 영상처럼 한쪽 팔다리가 가려져도 그림이 기본값(아래로 늘어짐)으로 깨지지 않게 메운다.
 * 판정 각도([angles])에는 쓰지 않는다.
 *
 * - 가운데 관절(팔꿈치·무릎)이 가려지고 끝이 보이면 뿌리→끝 직선 방향을 두 뼈에 넣는다.
 * - 끝(손목·발목)만 가려지면 위쪽 뼈 방향으로 곧게 연장한다.
 * - 그래도 빈 뼈는 반대쪽 같은 뼈 값을 복사한다(반대쪽 몸에 가려졌다고 본다).
 */
fun guideBones(frame: PoseFrame): Map<Bone, Float> {
    val bones = boneDirections(frame).toMutableMap()
    val lm = frame.landmarks
    fun dir(a: Joint, b: Joint): Float? {
        val p = lm[a] ?: return null
        val q = lm[b] ?: return null
        val dx = (q.x - p.x) * frame.imageWidth
        val dy = (q.y - p.y) * frame.imageHeight
        return if (dx == 0f && dy == 0f) null else Math.toDegrees(atan2(dy, dx).toDouble()).toFloat()
    }
    for ((upper, lower) in LIMBS) {
        if (upper.to.single() !in lm) dir(upper.from.single(), lower.to.single())?.let { bones[upper] = it; bones[lower] = it }
        else if (lower.to.single() !in lm) bones[upper]?.let { bones[lower] = it }
    }
    for (bone in Bone.entries) {
        if (bone !in bones) bones[Bone.valueOf(bone.name.replace("LEFT", "#").replace("RIGHT", "LEFT").replace("#", "RIGHT"))]?.let { bones[bone] = it }
    }
    return bones
}

/**
 * 운동 영상의 각도 시계열로 채보를 만든다. 박자에 맞춰 자르지 않고, 먼저 멈추거나 방향을 바꾸는 순간(핵심 자세)을 찾고
 * 반복 패턴을 잡은 뒤 마지막에 박자 격자에 배치한다.
 *
 * 0. 영상 전체 움직임 범위가 [ChartGenThresholds.DISCRIMINATIVE_DEG] 미만인 관절은 뺀다.
 * 1. 각도를 이동 중앙값으로 다듬고, 가장 빠른 관절 속도가 [ChartGenThresholds.STILL_SPEED_DEG_PER_S] 미만인 구간마다 핵심 자세 하나.
 *    멈추지 않고 꺾는 자세(스쿼트 바닥·점핑잭)는 가장 크게 움직이는 관절의 꼭짓점([turningPoints])으로 더한다.
 * 2. 핵심 자세를 군집으로 묶고 한 번만 나온 군집은 잡음으로 버린다.
 * 3. 가장 길게 연속 반복되는 길이 2~4 패턴만 남긴다(앞뒤 준비 동작 제거). 없으면 전체를 한 번.
 * 4. 기존 자세와 [GradeThresholds.GREAT_MIN] 이상 맞으면 그 id, 아니면 다른 자세와 크게 다른 관절만 넣은 새 자세.
 * 5. 반복 시작 기준 상대 시각을 박으로 반올림해 자세·휴식 박 수를 정한다.
 *
 * @return 핵심 자세를 찾지 못하면(프레임이 2개 미만이거나, 멈추는 순간 없이 30° 미만으로 떨기만 할 때) null. 화면은 "동작을 찾지 못했다"로 안내한다.
 */
fun generateChart(samples: List<AngleSample>, chartId: String, known: List<TargetPose> = TARGET_POSES): GeneratedChart? {
    // 영상 내내 거의 안 움직이는 관절(바벨 받친 팔 등)은 자세를 가르지 못하고 회차마다 흔들림만 더하므로 뺀다.
    val smoothed = smooth(samples).let { s ->
        val moving = s.flatMap { it.angles.keys }.toSet()
            .filter { j -> spread(s.mapNotNull { it.angles[j] }) >= ChartGenThresholds.DISCRIMINATIVE_DEG }.toSet()
        if (moving.isEmpty()) s else s.map { it.copy(angles = it.angles.filterKeys { j -> j in moving }) }
    }
    val stills = keyPoses(smoothed)
    val turns = turningPoints(smoothed)
        .filter { t -> stills.none { t.timeMs in (it.startMs - ChartGenThresholds.MIN_KEY_GAP_MS)..(it.endMs + ChartGenThresholds.MIN_KEY_GAP_MS) } }
        .map { Key(it.timeMs, it.timeMs, it.angles, it.bones) }
    val keys = (stills + turns).sortedBy { it.startMs }
    if (keys.isEmpty()) return null

    val clusters = cluster(keys)
    val kept = clusters.indices.filter { clusters[it].size >= 2 }.ifEmpty { clusters.indices.toList() }.toSet()
    val labeled = merge(keys.mapIndexedNotNull { i, k -> labelOf(clusters, i).takeIf { it in kept }?.let { k to it } })
    val (start, length, reps) = repeatedRun(labeled.map { it.second })
    val run = labeled.subList(start, start + length * reps)

    val used = run.take(length).map { it.second }
    val centers = clusters.associateIndexed { c -> center(clusters[c].map { keys[it].angles }) }
    var customNo = 0
    val poseOf = used.distinct().associateWith { c ->
        // 다른 자세도 GREAT 이상으로 맞는 기존 자세는 두 자세를 가르지 못하므로 쓰지 않는다.
        // 기존 자세가 보는 관절을 다 잴 수 없으면 일부 관절만으로 맞았다고 볼 수 없으므로 쓰지 않는다.
        // 이 자세를 다른 자세와 가르는 관절을 기존 자세가 다 보지 않으면 다른 동작일 수 있으므로 쓰지 않는다(스쿼트 ≠ high_knee).
        val others = used.distinct().filter { it != c }.map { centers.getValue(it) }
        val disc = discriminativeJoints(c, clusters, keys, centers, used.distinct())
        known.filter { k ->
            k.targetAngles.keys.all { it in centers.getValue(c) } && k.targetAngles.keys.containsAll(disc) &&
                others.none { matchRate(it, k) >= GradeThresholds.GREAT_MIN }
        }
            .maxByOrNull { matchRate(centers.getValue(c), it) }
            ?.takeIf { matchRate(centers.getValue(c), it) >= GradeThresholds.GREAT_MIN }
            ?: newPose("custom_${chartId}_${++customNo}", "자세 $customNo", c, clusters, keys, centers, used.distinct())
    }

    val beatMs = 60_000f / ChartGenThresholds.BPM
    val bases = (0 until reps).map { run[it * length].first.startMs }
    val period = if (reps > 1) median(bases.zipWithNext { a, b -> (b - a).toFloat() }) else null
    val rel = (0 until length).map { j ->
        val starts = (0 until reps).map { (run[it * length + j].first.startMs - bases[it]).toFloat() }
        val ends = (0 until reps).map { (run[it * length + j].first.endMs - bases[it]).toFloat() }
        median(starts) to median(ends)
    }
    val cycle = buildList {
        rel.forEachIndexed { j, (s, e) ->
            val startBeat = (s / beatMs).roundToInt()
            // 추후 개선: 현재 poseBeats·rest 에 상한이 없어 UserChartCodec.MAX_BEATS(16)를 넘을 수 있다. 계획은 UserChartCodec.MAX_BEATS 주석 참고.
            val poseBeats = max(1, (e / beatMs).roundToInt() - startBeat)
            add(ChartItem.Pose(poseOf.getValue(used[j]).id, poseBeats))
            val next = if (j + 1 < length) rel[j + 1].first else period
            if (next != null) {
                val rest = (next / beatMs).roundToInt() - startBeat - poseBeats
                if (rest > 0) add(ChartItem.Rest(rest))
            }
        }
    }
    val items = listOf(ChartItem.Rest(ChartGenThresholds.LEAD_IN_BEATS)) +
        List(reps) { cycle }.flatten().dropLastWhile { it is ChartItem.Rest }
    return GeneratedChart(Chart(ChartGenThresholds.BPM, items), poseOf.values.distinctBy { it.id })
}

private class Key(val startMs: Long, val endMs: Long, val angles: Map<Joint, Float>, val bones: Map<Bone, Float>)

private fun smooth(samples: List<AngleSample>): List<AngleSample> {
    val half = ChartGenThresholds.SMOOTH_WINDOW / 2
    return samples.mapIndexed { i, s ->
        val window = samples.subList(max(0, i - half), minOf(samples.size, i + half + 1))
        s.copy(angles = s.angles.keys.associateWith { j -> median(window.mapNotNull { it.angles[j] }) })
    }
}

/** 멈춘 프레임이 이어진 구간마다 가운데 프레임 각도로 핵심 자세 하나. */
private fun keyPoses(s: List<AngleSample>): List<Key> {
    if (s.size < 2) return emptyList()
    val still = s.indices.map { i ->
        val (a, b) = if (i == 0) s[0] to s[1] else s[i - 1] to s[i]
        val dt = (b.timeMs - a.timeMs).coerceAtLeast(1) / 1000f
        val speeds = a.angles.keys.filter { it in b.angles }.map { abs(b.angles.getValue(it) - a.angles.getValue(it)) / dt }
        speeds.isNotEmpty() && speeds.max() < ChartGenThresholds.STILL_SPEED_DEG_PER_S
    }
    val keys = mutableListOf<Key>()
    var i = 0
    while (i < s.size) {
        if (!still[i]) { i++; continue }
        var j = i
        while (j + 1 < s.size && still[j + 1]) j++
        val mid = s[(i + j) / 2]
        val last = keys.lastOrNull()
        if (last != null && s[i].timeMs - last.endMs < ChartGenThresholds.MIN_KEY_GAP_MS &&
            distance(last.angles, mid.angles) < ChartGenThresholds.CLUSTER_DIST_DEG
        ) {
            keys[keys.lastIndex] = Key(last.startMs, s[j].timeMs, last.angles, last.bones)
        } else {
            keys += Key(s[i].timeMs, s[j].timeMs, mid.angles, mid.bones)
        }
        i = j + 1
    }
    return keys
}

/**
 * 멈추지 않고 꺾는 핵심 자세 후보. 움직임 범위가 가장 큰 관절 하나를 따라가며, 범위의
 * [ChartGenThresholds.TURN_RATIO] 이상 되돌아간 꼭짓점 프레임을 돌려준다. 범위가 [ChartGenThresholds.DISCRIMINATIVE_DEG]
 * 미만이면 움직임이 없다고 보고 빈 목록이다.
 */
private fun turningPoints(s: List<AngleSample>): List<AngleSample> {
    val joint = s.flatMap { it.angles.keys }.toSet().maxByOrNull { j -> spread(s.mapNotNull { it.angles[j] }) } ?: return emptyList()
    val pts = s.filter { joint in it.angles }
    val range = spread(pts.map { it.angles.getValue(joint) })
    if (range < ChartGenThresholds.DISCRIMINATIVE_DEG) return emptyList()
    val minTurn = range * ChartGenThresholds.TURN_RATIO
    val out = mutableListOf<AngleSample>()
    var ext = pts.first()
    var dir = 0f
    for (p in pts.drop(1)) {
        val d = p.angles.getValue(joint) - ext.angles.getValue(joint)
        when {
            dir == 0f -> if (abs(d) >= minTurn) { dir = sign(d); ext = p }
            d * dir > 0 -> ext = p
            -d * dir >= minTurn -> { out += ext; dir = -dir; ext = p }
        }
    }
    return out
}

/** 튀는 값에 흔들리지 않는 움직임 범위(상위 5%와 하위 5% 차). */
private fun spread(values: List<Float>): Float {
    if (values.size < 2) return 0f
    val v = values.sorted()
    return v[(v.size * 0.95f).toInt().coerceAtMost(v.lastIndex)] - v[(v.size * 0.05f).toInt()]
}

/** 리더 군집화. 결과는 군집마다 속한 핵심 자세 번호 목록. */
private fun cluster(keys: List<Key>): List<List<Int>> {
    val members = mutableListOf<MutableList<Int>>()
    keys.forEachIndexed { i, k ->
        val nearest = members.minByOrNull { distance(center(it.map { m -> keys[m].angles }), k.angles) }
        if (nearest != null && distance(center(nearest.map { keys[it].angles }), k.angles) < ChartGenThresholds.CLUSTER_DIST_DEG) {
            nearest += i
        } else {
            members += mutableListOf(i)
        }
    }
    return members
}

private fun labelOf(clusters: List<List<Int>>, key: Int) = clusters.indexOfFirst { key in it }

/** 같은 자세가 연달아 잡힌 핵심 자세는 하나로 합친다. */
private fun merge(labeled: List<Pair<Key, Int>>): List<Pair<Key, Int>> = labeled.fold(mutableListOf()) { acc, (k, c) ->
    val last = acc.lastOrNull()
    if (last != null && last.second == c) acc[acc.lastIndex] = Key(last.first.startMs, k.endMs, last.first.angles, last.first.bones) to c
    else acc += k to c
    acc
}

/** 연속 반복으로 가장 많이 덮는 (시작, 패턴 길이, 반복 수). 2회 이상 반복이 없으면 전체를 한 번. */
private fun repeatedRun(labels: List<Int>): Triple<Int, Int, Int> {
    var best: Triple<Int, Int, Int>? = null
    for (p in 2..4) for (s in 0..labels.size - p) {
        val pattern = labels.subList(s, s + p)
        var r = 1
        while (s + (r + 1) * p <= labels.size && labels.subList(s + r * p, s + (r + 1) * p) == pattern) r++
        if (r >= 2 && (best == null || r * p > best.second * best.third)) best = Triple(s, p, r)
    }
    return best ?: Triple(0, labels.size, 1)
}

/** 군집 [c]의 핵심 자세 대부분에서 잰 관절. */
private fun coveredJoints(c: Int, clusters: List<List<Int>>, keys: List<Key>, centers: Map<Int, Map<Joint, Float>>): List<Joint> {
    val members = clusters[c].map { keys[it] }
    return centers.getValue(c).keys.filter { j -> members.count { j in it.angles } >= ChartGenThresholds.JOINT_COVERAGE * members.size }
}

/** 군집 [c]를 채보의 다른 자세와 가르는 관절: 다른 자세 중심과 [ChartGenThresholds.DISCRIMINATIVE_DEG] 이상 다른 관절. */
private fun discriminativeJoints(
    c: Int, clusters: List<List<Int>>, keys: List<Key>, centers: Map<Int, Map<Joint, Float>>, used: List<Int>,
): List<Joint> {
    val center = centers.getValue(c)
    val others = used.filter { it != c }.map { centers.getValue(it) }
    return coveredJoints(c, clusters, keys, centers).filter { j ->
        others.any { o -> o[j]?.let { abs(it - center.getValue(j)) >= ChartGenThresholds.DISCRIMINATIVE_DEG } == true }
    }
}

private fun newPose(
    id: String, name: String, c: Int, clusters: List<List<Int>>, keys: List<Key>,
    centers: Map<Int, Map<Joint, Float>>, used: List<Int>,
): TargetPose {
    val members = clusters[c].map { keys[it] }
    val center = centers.getValue(c)
    val joints = discriminativeJoints(c, clusters, keys, centers, used).ifEmpty { coveredJoints(c, clusters, keys, centers) }
    val representative = members.minBy { distance(center, it.angles) }
    return TargetPose(id, name, joints.associateWith { center.getValue(it) }, TARGET_POSE_TOLERANCE_DEG, boneDirections = representative.bones)
}

private fun center(angles: List<Map<Joint, Float>>): Map<Joint, Float> =
    angles.flatMap { it.keys }.toSet().associateWith { j -> angles.mapNotNull { it[j] }.average().toFloat() }

/**
 * 공통으로 잰 관절의 평균 각도 차. 공통 관절이 없으면 무한대.
 * 판정([matchRate])이 관절 점수 평균을 쓰므로 같은 기준으로 묶는다. 안 움직이는 관절은 [generateChart]가 미리 빼므로
 * 차이가 그 관절들에 묻히지 않는다. 최대 차를 쓰면 회차마다 조금씩 다른 동작(점핑잭 첫 회만 팔을 더 높이 듦)이 갈라진다.
 */
private fun distance(a: Map<Joint, Float>, b: Map<Joint, Float>): Float {
    val common = a.keys.filter { it in b }
    return if (common.isEmpty()) Float.POSITIVE_INFINITY else common.map { abs(a.getValue(it) - b.getValue(it)) }.average().toFloat()
}

private fun median(values: List<Float>): Float = values.sorted().let { v ->
    if (v.size % 2 == 1) v[v.size / 2] else (v[v.size / 2 - 1] + v[v.size / 2]) / 2
}

private fun <V> List<List<Int>>.associateIndexed(f: (Int) -> V): Map<Int, V> = indices.associateWith(f)
