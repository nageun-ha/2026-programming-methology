package com.example.prm_project.judge

import com.example.prm_project.model.Bone
import com.example.prm_project.model.Chart
import com.example.prm_project.model.ChartItem
import com.example.prm_project.model.DetectionState
import com.example.prm_project.model.Landmark
import com.example.prm_project.model.PoseFrame
import com.example.prm_project.pose.FakePoseSource
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * 채보의 모범 자세를 시간에 맞춰 사람처럼 따라 하는 자세를 만든다. 카메라 좌표는 쓰지 않는다.
 *
 * - 박자마다 그 박자의 모범 자세로 천천히(ease-in-out) 옮겨 간다. 휴식 박자는 서 있는 자세다.
 * - [seed]마다 반응 속도, 빠르기, 버릇, 흔들림이 달라 모범과 딱 맞지 않고 사람마다 다르게 움직인다.
 */
class FollowMotion(chart: Chart, seed: Long) {
    private val beatMs = 60_000L / chart.bpm
    private val targets = TARGET_POSES.associate { it.id to it.boneDirections }
    private val beatBones: List<Map<Bone, Float>> = chart.items.flatMap { item ->
        val bones = (item as? ChartItem.Pose)?.let { targets[it.poseId] }?.takeIf { it.isNotEmpty() } ?: STANDING_BONES
        List(item.beats) { bones }
    }
    private val itemOfBeat = chart.items.flatMapIndexed { index, item -> List(item.beats) { index } }
    private val random = Random(seed)

    /** 채보 카드를 보고 박자보다 조금 먼저 움직이기 시작해, 박자 대부분을 써서 자세를 잡는다. */
    private val reactionMs = random.nextLong(-320L, -100L)
    private val moveMs = random.nextLong(650L, 900L).coerceAtMost((beatMs * 0.95).toLong())
    private val beatJitterMs = List(beatBones.size + 1) { random.nextLong(-70L, 70L) }
    private val beatPace = List(beatBones.size + 1) { 0.85f + random.nextFloat() * 0.3f }

    /** 몸통이 먼저, 팔다리 끝이 나중에 움직인다. */
    private val boneDelayMs = Bone.entries.associateWith { bone ->
        val base = when (bone) {
            Bone.TORSO, Bone.NECK -> 0L
            Bone.LEFT_UPPER_ARM, Bone.RIGHT_UPPER_ARM, Bone.LEFT_THIGH, Bone.RIGHT_THIGH -> 40L
            else -> 90L
        }
        base + random.nextLong(0L, 60L)
    }

    /** 버릇(±6°), 덜 함(모범까지 80~100%), 자세 세 번에 한 번쯤 한두 뼈가 12~25° 벗어남, 박자마다 ±3°. */
    private val habit = Bone.entries.associateWith { random.nextFloat() * 12f - 6f }
    private val itemReach = chart.items.map { Bone.entries.associateWith { 0.8f + random.nextFloat() * 0.2f } }
    private val itemSlip = chart.items.map {
        if (random.nextFloat() >= 0.35f) emptyMap()
        else Bone.entries.filter { it != Bone.TORSO && it != Bone.NECK }.shuffled(random).take(1 + random.nextInt(2))
            .associateWith { (12f + random.nextFloat() * 13f) * (if (random.nextBoolean()) 1f else -1f) }
    }
    private val beatErrors = List(beatBones.size + 1) { Bone.entries.associateWith { random.nextFloat() * 6f - 3f } }

    /** 숨 쉬듯 흔들림. */
    private val swayAmp = Bone.entries.associateWith { if (it == Bone.TORSO || it == Bone.NECK) 1.5f else 1.5f + random.nextFloat() * 2.5f }
    private val swayPeriodMs = Bone.entries.associateWith { 1_600.0 + random.nextDouble() * 1_400.0 }
    private val swayPhase = Bone.entries.associateWith { random.nextDouble() * 2 * PI }

    /** 운동 시작부터 [elapsedMs] 지났을 때의 프레임. null이면 시작 전이라 서서 흔들리기만 한다. [clockMs]는 흔들림과 시각에 쓴다. */
    fun frameAt(elapsedMs: Long?, clockMs: Long): PoseFrame {
        val base = if (elapsedMs == null) STANDING_BONES else followAt(elapsedMs)
        val bones = base.mapValues { (bone, deg) ->
            deg + swayAmp.getValue(bone) * sin(2 * PI * clockMs / swayPeriodMs.getValue(bone) + swayPhase.getValue(bone)).toFloat()
        }
        val guide = buildGuidePose(bones, BODY) ?: return BODY.copy(timestampMs = clockMs)
        val landmarks = guide.points.mapValues { (_, p) -> Landmark(p.x, p.y, 0.99f) }
        return PoseFrame(landmarks, BODY.imageWidth, BODY.imageHeight, clockMs, DetectionState.DETECTED)
    }

    private fun startOf(beat: Int) = beat * beatMs + reactionMs + beatJitterMs[beat]

    private fun keyOf(beat: Int): Map<Bone, Float> {
        val bones = beatBones.getOrNull(beat) ?: STANDING_BONES
        val error = beatErrors[beat]
        val item = itemOfBeat.getOrNull(beat)
        val slip = item?.let { itemSlip[it] }.orEmpty()
        return bones.mapValues { (bone, deg) ->
            val standing = STANDING_BONES.getValue(bone)
            val reach = item?.let { itemReach[it].getValue(bone) } ?: 1f
            standing + shortestDelta(standing, deg) * reach + habit.getValue(bone) + (slip[bone] ?: 0f) + error.getValue(bone)
        }
    }

    /** 옮겨 가는 도중 다음 박자가 시작되면 그때 몸이 있던 자리에서 이어서 옮겨 가므로 튀지 않는다. 마지막 박자 뒤에는 서 있는 자세로 돌아간다. */
    private fun followAt(elapsedMs: Long): Map<Bone, Float> {
        var beat = -1
        for (i in 0..beatBones.size) if (startOf(i) <= elapsedMs) beat = i else break
        var pose = STANDING_BONES
        for (i in 0 until beat) pose = moveToward(pose, i, startOf(i + 1))
        return if (beat < 0) pose else moveToward(pose, beat, elapsedMs)
    }

    private fun moveToward(from: Map<Bone, Float>, beat: Int, atMs: Long): Map<Bone, Float> {
        val to = keyOf(beat)
        val duration = moveMs * beatPace[beat]
        return Bone.entries.associateWith { bone ->
            val p = ((atMs - startOf(beat) - boneDelayMs.getValue(bone)) / duration).coerceIn(0f, 1f)
            val a = from[bone] ?: STANDING_BONES.getValue(bone)
            a + shortestDelta(a, to[bone] ?: STANDING_BONES.getValue(bone)) * p * p * (3f - 2f * p)
        }
    }

    private companion object {
        val BODY: PoseFrame = FakePoseSource().frameAt(0)
        val STANDING_BONES: Map<Bone, Float> = boneDirections(BODY)

        fun shortestDelta(from: Float, to: Float): Float = ((to - from) % 360f + 540f) % 360f - 180f
    }
}
