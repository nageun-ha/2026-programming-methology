package com.example.prm_project.chartgen

import com.example.prm_project.judge.GradeThresholds
import com.example.prm_project.judge.JOINT_ANGLES
import com.example.prm_project.judge.boneDirections
import com.example.prm_project.judge.matchRate
import com.example.prm_project.model.Bone
import com.example.prm_project.model.DetectionState
import com.example.prm_project.model.Landmark
import com.example.prm_project.model.PoseFrame
import com.example.prm_project.model.ChartItem
import com.example.prm_project.model.Joint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartGeneratorTest {
    private val base = JOINT_ANGLES.keys.associateWith { 160f } // 실제 angles()가 내는 8개 관절
    private val pushDown = base + mapOf(Joint.LEFT_ELBOW to 90f, Joint.RIGHT_ELBOW to 90f)
    private val pushUp = base + mapOf(Joint.LEFT_ELBOW to 170f, Joint.RIGHT_ELBOW to 170f)

    /** 자세를 [Seg.holdMs] 동안 유지하고 [Seg.moveMs] 동안 다음 자세로 선형 이동하는 10fps 시계열. */
    private data class Seg(val angles: Map<Joint, Float>, val holdMs: Long, val moveMs: Long = 0)

    private fun track(segs: List<Seg>): List<AngleSample> {
        val out = mutableListOf<AngleSample>()
        var t = 0L
        segs.forEachIndexed { i, seg ->
            repeat((seg.holdMs / 100).toInt()) { out += AngleSample(t, seg.angles); t += 100 }
            val next = segs.getOrNull(i + 1)?.angles ?: return@forEachIndexed
            val steps = (seg.moveMs / 100).toInt()
            for (k in 1..steps) {
                val f = k / (steps + 1f)
                out += AngleSample(t, seg.angles.mapValues { (j, a) -> a + (next.getValue(j) - a) * f }); t += 100
            }
        }
        return out
    }

    private fun pushups(reps: Int, holdMs: Long, moveMs: Long) =
        List(reps) { listOf(Seg(pushDown, holdMs, moveMs), Seg(pushUp, holdMs, moveMs)) }.flatten()

    @Test
    fun `T1 팔굽혀펴기는 팔꿈치만 판정하는 새 자세 두 개의 1박 반복이 된다`() {
        val g = generateChart(track(pushups(reps = 5, holdMs = 1000, moveMs = 0)), "p")!!

        assertEquals(2, g.poses.size)
        g.poses.forEach { assertEquals(setOf(Joint.LEFT_ELBOW, Joint.RIGHT_ELBOW), it.targetAngles.keys) }
        val (down, up) = g.poses.map { it.id }
        val expected = listOf(ChartItem.Rest(3)) + List(5) { listOf(ChartItem.Pose(down, 1), ChartItem.Pose(up, 1)) }.flatten()
        assertEquals(expected, g.chart.items)
    }

    @Test
    fun `T2 기존 스쿼트와 맞는 자세는 기존 id를 쓴다`() {
        val squat = base + mapOf(Joint.LEFT_SHOULDER to 125f, Joint.LEFT_HIP to 75f, Joint.LEFT_KNEE to 80f)
        val stand = base + mapOf(Joint.LEFT_SHOULDER to 10f, Joint.LEFT_HIP to 175f, Joint.LEFT_KNEE to 178f)
        val g = generateChart(track(List(3) { listOf(Seg(squat, 4000), Seg(stand, 2000)) }.flatten()), "s")!!

        val items = g.chart.items.drop(1)
        assertEquals(ChartItem.Pose("squat", 4), items[0])
        assertTrue(g.poses.any { it.id == "squat" })
        assertEquals(6, items.size)
    }

    @Test
    fun `T3 앞쪽 준비 동작은 채보에서 빠진다`() {
        val warmup = listOf(80f, 120f, 40f).map { a -> Seg(base + mapOf(Joint.LEFT_KNEE to a, Joint.LEFT_HIP to a), 500) }
        val plain = generateChart(track(pushups(5, 1000, 0)), "p")!!
        val withWarmup = generateChart(track(warmup + pushups(5, 1000, 0)), "p")!!

        assertEquals(plain.chart, withWarmup.chart)
    }

    @Test
    fun `T4 올라간 자세를 내려간 자세로 판정하면 GREAT 미만이다`() {
        val g = generateChart(track(pushups(5, 1000, 0)), "p")!!
        val down = g.poses.single { it.targetAngles.getValue(Joint.LEFT_ELBOW) < 130f }

        assertTrue(matchRate(pushUp, down) < GradeThresholds.GREAT_MIN)
        assertTrue(matchRate(pushDown, down) >= GradeThresholds.PERFECT_MIN)
    }

    @Test
    fun `T5 한 반복 길이를 박 수로 반올림한다`() {
        fun beatsPerRep(holdMs: Long, moveMs: Long): Int {
            val items = generateChart(track(pushups(5, holdMs, moveMs)), "p")!!.chart.items.drop(1)
            return (items.sumOf { it.beats } + 1) / 5 // 마지막 반복의 꼬리 휴식은 잘리므로 1을 더해 맞춘다
        }
        assertEquals(2, beatsPerRep(holdMs = 800, moveMs = 200))
        assertEquals(3, beatsPerRep(holdMs = 1000, moveMs = 500))
    }


    @Test
    fun `T9 멈추지 않고 꺾는 자세도 핵심 자세로 잡는다`() {
        // 스쿼트 4회: 1초 서 있다가 0.6초 내려가 바로 0.6초 올라온다. 골반은 무릎보다 0.2초 늦게 꺾여(실제 영상처럼)
        // 바닥에서는 어느 프레임도 모든 관절이 함께 멈추지 않는다.
        fun shape(p: Long): Float = when {
            p < 1000 -> 175f
            p < 1600 -> 175f - (p - 1000) / 600f * 90f
            p < 2200 -> 85f + (p - 1600) / 600f * 90f
            else -> 175f
        }
        val samples = (0L until 4 * 3000L step 100).map { t ->
            val knee = shape(Math.floorMod(t, 3000L))
            val hip = shape(Math.floorMod(t - 200, 3000L))
            AngleSample(t, mapOf(Joint.LEFT_KNEE to knee, Joint.RIGHT_KNEE to knee, Joint.LEFT_HIP to hip, Joint.RIGHT_HIP to hip))
        }
        val g = generateChart(samples, "s")!!

        assertEquals(2, g.poses.size)
        val poses = g.chart.items.filterIsInstance<ChartItem.Pose>()
        assertEquals(8, poses.size)
        assertEquals(poses.take(2).map { it.poseId }, poses.takeLast(2).map { it.poseId })
    }

    @Test
    fun `T10 기존 자세의 관절을 다 잴 수 없으면 기존 자세로 맞추지 않는다`() {
        // 두 자세는 골반만 다르다(175 ↔ 145). jumping_jack(어깨 150·골반 155)은 골반을 보지만 어깨를 잴 수 없으므로
        // 골반만으로(오차 10° → GREAT) 맞았다고 보지 않는다.
        val stand = mapOf(Joint.LEFT_HIP to 175f, Joint.RIGHT_HIP to 175f)
        val lean = mapOf(Joint.LEFT_HIP to 145f, Joint.RIGHT_HIP to 145f)
        val g = generateChart(track(List(4) { listOf(Seg(stand, 1000), Seg(lean, 1000)) }.flatten()), "s")!!

        assertTrue(g.poses.none { it.id == "jumping_jack" })
    }

    @Test
    fun `T11 기존 자세가 이 자세를 가르는 관절을 다 보지 않으면 매칭하지 않는다`() {
        // 양쪽 무릎·골반을 굽히는 스쿼트 바닥은 왼다리만 보는 high_knee(왼골반 90, 왼무릎 90)와 왼쪽 각도가 같아도 다른 동작이다.
        val stand = mapOf(Joint.LEFT_SHOULDER to 30f, Joint.LEFT_HIP to 170f, Joint.RIGHT_HIP to 170f, Joint.LEFT_KNEE to 175f, Joint.RIGHT_KNEE to 175f)
        // 어깨도 함께 움직여(30→65°) 관절을 다 잴 수 있어도, 오른다리를 보지 않는 high_knee는 쓰지 않는다.
        val squat = mapOf(Joint.LEFT_SHOULDER to 65f, Joint.LEFT_HIP to 90f, Joint.RIGHT_HIP to 90f, Joint.LEFT_KNEE to 90f, Joint.RIGHT_KNEE to 90f)
        val g = generateChart(track(List(4) { listOf(Seg(stand, 1000), Seg(squat, 1000)) }.flatten()), "s")!!

        assertTrue(g.poses.none { it.id == "high_knee" })
    }

    @Test
    fun `T12 회차마다 진폭이 조금 달라도 같은 자세로 묶는다`() {
        // 점핑잭: 첫 회만 팔을 150°까지, 나머지는 128°. 평균 차 기준으로 한 자세다(판정도 평균 오차로 본다).
        fun arms(deg: Float) = mapOf(Joint.LEFT_SHOULDER to deg, Joint.RIGHT_SHOULDER to deg, Joint.LEFT_ELBOW to 120f, Joint.RIGHT_ELBOW to 120f)
        val down = arms(20f) + mapOf(Joint.LEFT_ELBOW to 170f, Joint.RIGHT_ELBOW to 170f)
        val g = generateChart(track(listOf(Seg(down, 1000), Seg(arms(150f), 1000)) + List(3) { listOf(Seg(down, 1000), Seg(arms(128f), 1000)) }.flatten()), "j")!!

        assertEquals(2, g.poses.size)
        assertEquals(8, g.chart.items.count { it is ChartItem.Pose })
    }

    @Test
    fun `T13 안 움직이는 관절이 많아도 움직이는 관절 차이로 두 자세를 가른다`() {
        // 팔꿈치만 60° 움직이고(110 ↔ 170) 나머지 6개 관절은 그대로다. 8개 평균이면 차이가 15°로 묻힌다.
        val bent = base + mapOf(Joint.LEFT_ELBOW to 110f, Joint.RIGHT_ELBOW to 110f)
        val straight = base + mapOf(Joint.LEFT_ELBOW to 170f, Joint.RIGHT_ELBOW to 170f)
        val g = generateChart(track(List(4) { listOf(Seg(bent, 1000), Seg(straight, 1000)) }.flatten()), "p")!!

        assertEquals(2, g.poses.size)
    }

    @Test
    fun `T14 핵심 자세가 없으면 null이다`() {
        assertNull(generateChart(emptyList(), "x"))
        // 멈추는 순간 없이 20°만 떨면(속도 200°/s, 범위 30° 미만) 핵심 자세가 없다.
        val jitter = (0 until 50).map { i -> AngleSample(i * 100L, base + mapOf(Joint.LEFT_ELBOW to if (i % 2 == 0) 150f else 170f)) }
        assertNull(generateChart(jitter, "x"))
    }

    @Test
    fun `T15 다른 사람으로 두 번 바뀐 구간은 반복을 끊어 채보가 짧아진다(추출 단계에서 걸러야 함)`() {
        // 팔굽혀펴기 5회 중 2·4회 뒤에 1초씩 옆 사람(앉은 자세)의 각도가 섞인다. 두 번 나와 잡음(1회 군집)으로 버려지지 않는다.
        val other = base + mapOf(Joint.LEFT_KNEE to 90f, Joint.RIGHT_KNEE to 90f, Joint.LEFT_HIP to 90f, Joint.RIGHT_HIP to 90f)
        val swapped = List(5) { i -> pushups(1, 1000, 0) + if (i == 1 || i == 3) listOf(Seg(other, 1000)) else emptyList() }.flatten()
        val g = generateChart(track(swapped), "w")!!
        // 현재 동작: 섞인 자세 B가 반복 패턴(아래·위)을 끊어, 가장 긴 연속 반복인 2회만 남는다(5회 → 2회).
        // B 자체는 채보에 들어가지 않지만 3회분이 사라진다. 그래서 추출 단계(extract.py)에서 사람 교대를 버린다.
        val (down, up) = g.poses.map { it.id }
        assertEquals(listOf(ChartItem.Rest(3)) + List(2) { listOf(ChartItem.Pose(down, 1), ChartItem.Pose(up, 1)) }.flatten(), g.chart.items)
        g.poses.forEach { assertEquals(setOf(Joint.LEFT_ELBOW, Joint.RIGHT_ELBOW), it.targetAngles.keys) }
    }

    /** 측면 팔굽혀펴기(오른쪽이 카메라 쪽): 머리가 오른쪽, 왼팔·왼다리는 곧게. 100x100이라 정규화 좌표 = 픽셀 비율. */
    private val side = mapOf(
        Joint.NOSE to (0.9f to 0.3f),
        Joint.LEFT_SHOULDER to (0.7f to 0.4f), Joint.RIGHT_SHOULDER to (0.7f to 0.4f),
        Joint.LEFT_ELBOW to (0.7f to 0.6f), Joint.RIGHT_ELBOW to (0.7f to 0.6f),
        Joint.LEFT_WRIST to (0.7f to 0.8f), Joint.RIGHT_WRIST to (0.8f to 0.7f), // 오른 손목만 꺾음: 복사와 연장이 구분되게
        Joint.LEFT_HIP to (0.4f to 0.4f), Joint.RIGHT_HIP to (0.4f to 0.4f),
        Joint.LEFT_KNEE to (0.25f to 0.5f), Joint.RIGHT_KNEE to (0.25f to 0.3f), // 오른 무릎만 굽힘: 복사와 연결이 구분되게
        Joint.LEFT_ANKLE to (0.1f to 0.6f), Joint.RIGHT_ANKLE to (0.1f to 0.6f),
    )

    private fun frame(hidden: Set<Joint> = emptySet()) = PoseFrame(
        landmarks = (side - hidden).mapValues { (_, p) -> Landmark(p.first, p.second, 1f) },
        imageWidth = 100, imageHeight = 100, timestampMs = 0, detection = DetectionState.DETECTED,
    )

    @Test
    fun `T6 무릎만 가려지면 골반에서 보이는 발목까지 직선으로 잇는다`() {
        val b = guideBones(frame(hidden = setOf(Joint.LEFT_KNEE)))
        val hipToAnkle = boneDirections(frame()).getValue(Bone.LEFT_THIGH) // 무릎이 골반-발목 직선 위라 같은 방향
        assertEquals(hipToAnkle, b.getValue(Bone.LEFT_THIGH), 0.5f)
        assertEquals(hipToAnkle, b.getValue(Bone.LEFT_SHIN), 0.5f)
    }

    @Test
    fun `T7 팔이 통째로 가려지면 반대쪽 팔을 복사하고 손목만 가려지면 위팔 방향으로 연장한다`() {
        val whole = guideBones(frame(hidden = setOf(Joint.LEFT_ELBOW, Joint.LEFT_WRIST)))
        assertEquals(whole.getValue(Bone.RIGHT_UPPER_ARM), whole.getValue(Bone.LEFT_UPPER_ARM), 0f)
        assertEquals(whole.getValue(Bone.RIGHT_FOREARM), whole.getValue(Bone.LEFT_FOREARM), 0f)
        val wristOnly = guideBones(frame(hidden = setOf(Joint.LEFT_WRIST)))
        assertEquals(wristOnly.getValue(Bone.LEFT_UPPER_ARM), wristOnly.getValue(Bone.LEFT_FOREARM), 0f)
    }

    @Test
    fun `T8 다 보이면 boneDirections 그대로다`() {
        assertEquals(boneDirections(frame()), guideBones(frame()))
    }
}
