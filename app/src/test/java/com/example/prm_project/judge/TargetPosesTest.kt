package com.example.prm_project.judge

import com.example.prm_project.model.Bone
import com.example.prm_project.model.DetectionState
import com.example.prm_project.model.Joint
import com.example.prm_project.model.Landmark
import com.example.prm_project.model.PoseFrame
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class TargetPosesTest {

    /** [directions]대로 관절을 이은 480×640 프레임. 뼈 길이는 모두 100px, 엉덩이 폭과 어깨 폭이 같다. */
    private fun frameFrom(directions: Map<Bone, Float>): PoseFrame {
        val px = mutableMapOf(Joint.LEFT_HIP to (260.0 to 400.0), Joint.RIGHT_HIP to (220.0 to 400.0))
        fun end(bone: Bone): Pair<Double, Double> {
            val rad = Math.toRadians(directions.getValue(bone).toDouble())
            val from = bone.from.map { px.getValue(it) }
            return from.sumOf { it.first } / from.size + cos(rad) * 100 to from.sumOf { it.second } / from.size + sin(rad) * 100
        }
        val (sx, sy) = end(Bone.TORSO)
        px[Joint.LEFT_SHOULDER] = sx + 20 to sy
        px[Joint.RIGHT_SHOULDER] = sx - 20 to sy
        for (bone in Bone.entries - Bone.TORSO) px[bone.to.single()] = end(bone)
        return frameOf(px.mapValues { (_, p) -> (p.first / W).toFloat() to (p.second / H).toFloat() })
    }
    private fun frameOf(points: Map<Joint, Pair<Float, Float>>) =
        PoseFrame(points.mapValues { Landmark(it.value.first, it.value.second, 1f) }, W, H, 0L, DetectionState.DETECTED)

    @Test
    fun `자세마다 뼈 방향이 targetAngles와 맞고 서 있는 사람에 가이드를 만들 수 있다`() {
        val standing = frameFrom(Bone.entries.associateWith { if (it == Bone.TORSO || it == Bone.NECK) -90f else 90f })
        for (target in TARGET_POSES) {
            val guide = buildGuidePose(target.boneDirections, standing)
            assertNotNull(target.id, guide)
            val guideFrame = frameOf(guide!!.points.mapValues { it.value.x to it.value.y })
            for (frame in listOf(frameFrom(target.boneDirections), guideFrame)) {
                val measured = angles(frame)
                for ((joint, deg) in target.targetAngles) assertEquals("${target.id} $joint", deg, measured.getValue(joint), 0.5f)
            }
        }
    }

    private companion object { const val W = 480; const val H = 640 }
}
