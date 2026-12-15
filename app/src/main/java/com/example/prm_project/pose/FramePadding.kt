package com.example.prm_project.pose

/** 원래 이미지 둘레에 붙인 여백(픽셀). */
internal data class Padding(val left: Int, val top: Int, val right: Int, val bottom: Int)

/**
 * 카메라 이미지를 늘려 MediaPipe에 넣기 위한 여백 크기 계산. 여백을 채우는 방법은 [LimbExtender]에 있다.
 *
 * 폰을 세워 두면 무릎 아래가 자주 잘린다. 다리가 이미지 경계에서 끊기면 MediaPipe가 사람 영역을 작게 잡아
 * 다른 관절까지 흔들리므로, 잘린 정강이가 들어갈 자리를 아래에 만든다(높이의 0.35).
 * 결과 좌표는 [originalWidth]·[originalHeight]와 [of]로 원래 이미지 기준으로 되돌린다.
 *
 * 위·옆 여백은 두지 않는다. 같은 녹화로 비교하니 사방으로 늘리면 아래만 늘릴 때보다 사람을 덜 찾았고
 * (95.9% → 93.7%), 얼굴이 위로 잘리면 늘린 줄무늬 때문에 엉뚱한 작은 뼈대를 냈다.
 */
internal object FramePadding {
    fun of(width: Int, height: Int) = Padding(side(width), top(height), side(width), bottom(height))

    fun paddedWidth(width: Int) = width + 2 * side(width)
    fun paddedHeight(height: Int) = height + top(height) + bottom(height)

    /** [paddedWidth]의 역. 원래 크기가 1 늘면 늘린 크기는 1 이상 늘어 정확히 되돌릴 수 있다. */
    fun originalWidth(padded: Int) = inverse(padded, ::paddedWidth)
    fun originalHeight(padded: Int) = inverse(padded, ::paddedHeight)

    @Suppress("UNUSED_PARAMETER")
    private fun side(width: Int) = 0

    @Suppress("UNUSED_PARAMETER")
    private fun top(height: Int) = 0
    private fun bottom(height: Int) = height * 7 / 20

    private fun inverse(padded: Int, f: (Int) -> Int): Int {
        var n = padded
        while (n > 0 && f(n) > padded) n--
        return n
    }
}
