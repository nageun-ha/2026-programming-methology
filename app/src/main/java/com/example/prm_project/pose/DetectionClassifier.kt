package com.example.prm_project.pose

import com.example.prm_project.model.DetectionState
import com.example.prm_project.model.EdgeWarning
import com.example.prm_project.model.Joint
import com.example.prm_project.model.Landmark
import com.example.prm_project.pose.DetectionThresholds.CROPPABLE_JOINTS
import com.example.prm_project.pose.DetectionThresholds.EDGE_MARGIN
import com.example.prm_project.pose.DetectionThresholds.MIN_LIKELIHOOD
import com.example.prm_project.pose.DetectionThresholds.OUT_MARGIN
import com.example.prm_project.pose.DetectionThresholds.SOFTWARE_LOSS_MAX_MS

/** 감지 상태 판단 기준값. 첫 통합 데모(#36) 후 실기기에서 조정한다. */
object DetectionThresholds {
    /** 신뢰도가 이 값 미만인 관절은 잡히지 않은 것으로 본다. */
    const val MIN_LIKELIHOOD = 0.5f

    /**
     * 관절 x가 좌우 가장자리에서 이 비율 안쪽이면 "가장자리에 닿았다"고 본다. 위아래는 머리·발이 자주 닿아 보지 않는다.
     * [EdgeWarning]은 네 방향 모두 이 비율 안쪽부터 오른다.
     */
    const val EDGE_MARGIN = 0.05f

    /** 좌표가 화면 경계를 이만큼 넘어야 "확실히 화면 밖"으로 본다. 경계 근처 추정 좌표의 흔들림을 무시한다. */
    const val OUT_MARGIN = 0.05f

    /** 가운데서 사라진 뒤 이 시간까지는 소프트웨어 원인으로 보고 직전 좌표를 유지한다. 넘으면 사용자 원인이다. */
    const val SOFTWARE_LOSS_MAX_MS = 1000L

    /**
     * 화면 밖으로 잘려도 이탈로 보지 않는 관절. 폰을 세워 두면 무릎 아래가 자주 잘리므로 무릎까지만 보여도 정상 감지로 본다.
     * 잘린 발목은 [Classification.outOfFrame]에는 그대로 넣어 판정에서 그 각도만 빼게 한다.
     */
    val CROPPABLE_JOINTS = setOf(Joint.LEFT_ANKLE, Joint.RIGHT_ANKLE)
}

/** [DetectionClassifier.classify] 결과. 같은 이름의 [com.example.prm_project.model.PoseFrame] 필드에 그대로 넣는다. */
data class Classification(
    val landmarks: Map<Joint, Landmark>,
    val state: DetectionState,
    val outOfFrame: Set<Joint> = emptySet(),
    val lowConfidence: Set<Joint> = emptySet(),
    val edge: EdgeWarning = EdgeWarning.NONE,
)

/**
 * 관절 위치와 신뢰도로 [DetectionState]를 정하고 [com.example.prm_project.model.PoseFrame]에 넣을 관절을 고른다.
 *
 * 입력은 정규화·회전·거울 반전을 마친 라이브러리 출력이다. 가려지거나 화면 밖인 관절도 추정 좌표가 들어 있고,
 * 화면 밖이면 좌표가 0~1을 벗어날 수 있다. 출력 관절은 화면 안(0~1)에 있고 신뢰도가 [MIN_LIKELIHOOD] 이상인 것만 남긴다.
 * 직전 프레임을 기억하므로 카메라를 연결할 때마다 새 인스턴스를 만들고 프레임 순서대로 넣는다.
 *
 * | 상황 | 상태 | 내보내는 관절 |
 * |---|---|---|
 * | 확실히 화면 밖(경계 + [OUT_MARGIN] 넘음)인 관절 없음 | DETECTED | 잡힌 관절 |
 * | 발목([CROPPABLE_JOINTS])만 확실히 화면 밖 (무릎까지 나옴) | DETECTED | 화면 안 관절 |
 * | 그 밖의 관절이 확실히 화면 밖 | USER_CAUSED_LOSS | 화면 안 관절 |
 * | 잡힌 관절 없음, 관절이 확실히 화면 밖이거나 직전에 좌우 가장자리에 닿아 있었음 | USER_CAUSED_LOSS | 없음 |
 * | 잡힌 관절 없음, 가운데서 사라진 지 [SOFTWARE_LOSS_MAX_MS] 이내 | SOFTWARE_LOSS | 직전 관절 (깜빡임 방지) |
 * | 잡힌 관절 없음, 그 시간을 넘김 또는 시각이 뒤로 감 | USER_CAUSED_LOSS | 없음 |
 */
class DetectionClassifier {
    private var lastSeen: Map<Joint, Landmark> = emptyMap()
    private var lastSeenAtEdge = false
    private var lostSinceMs: Long? = null
    private var lastEdge = EdgeWarning.NONE

    fun classify(raw: Map<Joint, Landmark>, timestampMs: Long): Classification {
        val result = decide(raw, timestampMs)
        // 잘려도 되는 발목은 가장자리 안내에서도 뺀다. 넣으면 발목이 아래로 잘릴 때마다 "뒤로 가 주세요"가 뜬다.
        val required = raw.filterKeys { it !in CROPPABLE_JOINTS }
        if (required.isNotEmpty()) lastEdge = edgeWarning(required.values)
        return result.copy(
            outOfFrame = raw.filterValues { !it.isInside() }.keys,
            lowConfidence = raw.filterValues { it.isInside() && it.likelihood < MIN_LIKELIHOOD }.keys,
            edge = if (result.state == DetectionState.SOFTWARE_LOSS) EdgeWarning.NONE else lastEdge,
        )
    }

    private fun decide(raw: Map<Joint, Landmark>, timestampMs: Long): Classification {
        // 화면 밖 관절은 신뢰도가 낮게 나오므로 신뢰도와 상관없이 raw로 본다. 잘려도 되는 발목은 빼고 본다.
        val partlyOut = raw.any { (joint, point) -> joint !in CROPPABLE_JOINTS && point.isClearlyOut() }
        val confident = raw.filterValues { it.likelihood >= MIN_LIKELIHOOD }
        if (confident.isEmpty()) return lost(timestampMs, wentOut = partlyOut)

        lostSinceMs = null
        val inside = confident.filterValues { it.isInside() }
        lastSeen = inside
        lastSeenAtEdge = partlyOut || inside.values.any { it.nearSideEdge() }
        return Classification(inside, if (partlyOut) DetectionState.USER_CAUSED_LOSS else DetectionState.DETECTED)
    }

    private fun lost(timestampMs: Long, wentOut: Boolean): Classification {
        val since = lostSinceMs ?: timestampMs.also { lostSinceMs = it }
        val softwareGlitch = !wentOut && lastSeen.isNotEmpty() && !lastSeenAtEdge &&
            timestampMs - since in 0..SOFTWARE_LOSS_MAX_MS // 음수(시각이 뒤로 감)도 이탈로 본다
        return if (softwareGlitch) Classification(lastSeen, DetectionState.SOFTWARE_LOSS)
        else Classification(emptyMap(), DetectionState.USER_CAUSED_LOSS)
    }

    private fun Landmark.isInside() = x in 0f..1f && y in 0f..1f

    private fun Landmark.isClearlyOut() =
        x < -OUT_MARGIN || x > 1 + OUT_MARGIN || y < -OUT_MARGIN || y > 1 + OUT_MARGIN

    private fun Landmark.nearSideEdge() = x < EDGE_MARGIN || x > 1 - EDGE_MARGIN

    // 화면 밖 좌표를 신뢰도와 상관없이 쓴다. 가벼운 모델은 밖으로 나간 관절을 경계 안쪽에 붙여 주므로 1까지 오르지 않는다(#18).
    private fun edgeWarning(points: Collection<Landmark>) = EdgeWarning(
        left = points.maxOf { towardEdge(it.x) },
        right = points.maxOf { towardEdge(1 - it.x) },
        top = points.maxOf { towardEdge(it.y) },
        bottom = points.maxOf { towardEdge(1 - it.y) },
    )

    /** 가장자리까지 남은 거리 [distance]가 [EDGE_MARGIN]이면 0, 경계 밖 [OUT_MARGIN]이면 1 */
    private fun towardEdge(distance: Float) = ((EDGE_MARGIN - distance) / (EDGE_MARGIN + OUT_MARGIN)).coerceIn(0f, 1f)
}
