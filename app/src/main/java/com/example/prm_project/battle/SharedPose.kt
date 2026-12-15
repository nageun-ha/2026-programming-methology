package com.example.prm_project.battle

import com.example.prm_project.model.GuidePoint
import com.example.prm_project.model.GuidePose
import com.example.prm_project.model.Joint
import com.example.prm_project.model.PoseFrame
import kotlin.math.roundToInt

/**
 * 상대에게 보내는 자세 하나. 카메라 영상은 보내지 않고 관절 위치만 보낸다.
 *
 * 좌표 규칙은 [com.example.prm_project.model.Landmark]와 같다(0~1, 거울 기준). 받은 쪽도 거울 방향 그대로 그리므로
 * 상대가 오른손을 들면 내가 오른손을 들었을 때와 같은 쪽에 보인다.
 *
 * @property imageWidth 보낸 쪽 카메라 이미지 너비. 비율만 쓴다.
 * @property points 잡힌 관절만 들어 있다.
 */
data class SharedPose(val imageWidth: Int, val imageHeight: Int, val points: Map<Joint, GuidePoint>) {

    /**
     * 보낼 문자열. 관절 13개를 [Joint] 순서대로 `x,y`(0~1000 정수)로 쓰고 없는 관절은 비운다. 최대 약 145자다.
     *
     * [tick]은 보낼 때마다 바꾸는 번호다. Firebase는 같은 값을 다시 쓰면 받는 쪽에 알리지 않으므로, 가만히 서 있어도
     * 받는 쪽이 "자세가 오고 있다"는 것을 알 수 있게 매번 다른 값을 보낸다. 받는 쪽은 이 번호를 쓰지 않는다.
     */
    fun encode(tick: Int = 0): String = buildString {
        append(imageWidth).append(',').append(imageHeight).append(',').append(tick)
        for (joint in Joint.entries) {
            append(';')
            points[joint]?.let { append(it.x.toUnit()).append(',').append(it.y.toUnit()) }
        }
    }

    companion object {
        /** 자세 공유를 끈 사람이 보내는 값. */
        const val NOT_SHARED = "off"

        /** 화면에 그릴 만큼 정밀하면 되므로 1/1000 단위로 보낸다. */
        private const val UNIT = 1000

        fun from(frame: PoseFrame) = SharedPose(
            frame.imageWidth,
            frame.imageHeight,
            frame.landmarks.mapValues { (_, it) -> GuidePoint(it.x, it.y) },
        )

        fun from(guide: GuidePose, imageWidth: Int, imageHeight: Int) = SharedPose(imageWidth, imageHeight, guide.points)

        /** [encode]의 반대. 형식이 맞지 않으면 null이다. */
        fun decode(text: String): SharedPose? {
            val parts = text.split(';')
            if (parts.size != Joint.entries.size + 1) return null
            // 머리는 `너비,높이,번호`다.
            val header = parts[0].split(',').mapNotNull { it.toIntOrNull() }
            if (header.size != 3) return null
            val size = header.take(2)
            if (size.any { it <= 0 }) return null
            val points = mutableMapOf<Joint, GuidePoint>()
            for ((index, joint) in Joint.entries.withIndex()) {
                val part = parts[index + 1]
                if (part.isEmpty()) continue
                val xy = part.split(',').mapNotNull { it.toIntOrNull() }
                if (xy.size != 2) return null
                points[joint] = GuidePoint(xy[0].toFloat() / UNIT, xy[1].toFloat() / UNIT)
            }
            return SharedPose(size[0], size[1], points)
        }

        private fun Float.toUnit(): Int = (coerceIn(0f, 1f) * UNIT).roundToInt()
    }
}

/** 상대 자세 창에 보여 줄 상태. */
sealed interface OpponentPose {
    /** 아직 받은 자세가 없다. */
    data object Waiting : OpponentPose

    /** 상대가 자세 공유를 껐다. */
    data object NotShared : OpponentPose

    /** 받은 자세. 같은 자세가 다시 와도 새 값으로 보이도록 [sequence]가 늘어난다. */
    data class Shown(val pose: SharedPose, val sequence: Int) : OpponentPose
}
