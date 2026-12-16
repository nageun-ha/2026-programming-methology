package com.example.prm_project.chartgen

import com.example.prm_project.model.Joint
import com.example.prm_project.model.PoseFrame
import kotlin.math.hypot
import kotlin.math.max

/** 사람 한 명의 몸통: 중심(어깨·골반 4점 평균, px)과 길이(어깨 중점-골반 중점, px). */
internal data class Torso(val x: Float, val y: Float, val length: Float)

private const val SEED_MS = 1000L
private const val JUMP_RATIO = 0.5f

/**
 * 영상 프레임마다 잡힌 여러 사람 중 주인공 한 사람만 남긴다. PC 추출기(extract.py)와 같은 규칙이다.
 *
 * 1. 처음 사람이 잡힌 뒤 ~1초 동안 몸통이 가장 큰 사람을 고른다(10% 이내로 비슷하면 많이 움직인 사람).
 * 2. 프레임마다 몸통 중심이 직전 대상과 가장 가까운 사람을 고른다.
 * 3. 그 사람도 0.5 × 몸통 길이보다 멀면 다른 사람으로 바뀐 것으로 보고 그 프레임을 버린다. 몸통 길이는 지금까지 본
 *    최대값을 쓴다(엎드리거나 숙이면 화면 속 몸통이 짧아져 문턱이 너무 작아진다).
 *
 * @param frames 시각마다 잡힌 사람들. 어깨·골반 4점이 없는 사람은 고를 수 없다.
 * @return 고른 사람의 프레임(시간순). 못 고른 시각은 빠진다.
 */
fun trackOnePerson(frames: List<List<PoseFrame>>): List<PoseFrame> {
    val people = frames.map { it.mapNotNull { f -> torso(f)?.let { t -> f to t } } }
    val t0 = people.firstOrNull { it.isNotEmpty() }?.first()?.first?.timestampMs ?: return emptyList()
    var target = seedTarget(people.filter { it.isNotEmpty() && it[0].first.timestampMs <= t0 + SEED_MS }.map { p -> p.map { it.second } })
        ?: return emptyList()
    return people.mapNotNull { candidates ->
        val k = choosePerson(candidates.map { it.second }, target) ?: return@mapNotNull null
        val picked = candidates[k].second
        target = picked.copy(length = max(target.length, picked.length))
        candidates[k].first
    }
}

/** [people] 중 [prev]에 가장 가까운 사람의 번호. 없거나 0.5 × 몸통 길이보다 멀면 null. */
internal fun choosePerson(people: List<Torso>, prev: Torso): Int? {
    val k = people.indices.minByOrNull { dist(people[it], prev) } ?: return null
    return k.takeIf { dist(people[k], prev) <= JUMP_RATIO * prev.length }
}

/** 처음 ~1초 프레임들에서 대상의 첫 몸통. 첫 프레임 사람마다 가까운 사람을 이어 궤적을 만들어 비교한다. */
internal fun seedTarget(firstFrames: List<List<Torso>>): Torso? {
    val start = firstFrames.firstOrNull { it.isNotEmpty() } ?: return null
    class Track(val first: Torso, val meanLength: Float, val motion: Float)
    val tracks = start.map { first ->
        val path = mutableListOf(first)
        for (frame in firstFrames) {
            val next = frame.minBy { dist(it, path.last()) }
            if (dist(next, path.last()) <= JUMP_RATIO * path.last().length) path += next
        }
        Track(first, path.map { it.length }.average().toFloat(), path.zipWithNext { a, b -> dist(a, b) }.sum())
    }
    val biggest = tracks.maxOf { it.meanLength }
    return tracks.filter { it.meanLength >= 0.9f * biggest }.maxBy { it.motion }.first
}

private fun torso(f: PoseFrame): Torso? {
    val p = listOf(Joint.LEFT_SHOULDER, Joint.RIGHT_SHOULDER, Joint.LEFT_HIP, Joint.RIGHT_HIP)
        .map { f.landmarks[it] ?: return null }
        .map { it.x * f.imageWidth to it.y * f.imageHeight }
    val (ls, rs, lh, rh) = p
    val length = hypot((ls.first + rs.first - lh.first - rh.first) / 2, (ls.second + rs.second - lh.second - rh.second) / 2)
    return Torso(p.sumOf { it.first.toDouble() }.toFloat() / 4, p.sumOf { it.second.toDouble() }.toFloat() / 4, length)
}

private fun dist(a: Torso, b: Torso) = hypot(a.x - b.x, a.y - b.y)
