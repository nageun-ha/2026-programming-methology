package com.example.prm_project.chartgen

import com.example.prm_project.model.DetectionState
import com.example.prm_project.model.Joint
import com.example.prm_project.model.Landmark
import com.example.prm_project.model.PoseFrame
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * 실제 영상 시험용. PC에서 뽑은 관절 CSV(AUTOCHART_CSV)로 채보를 만들어 출력한다. 환경 변수가 없으면 건너뛴다.
 * 신뢰도 0.5 미만 관절은 뺀다(추정값).
 */
class VideoCsvChartTest {
    @Test
    fun printChart() {
        val path = System.getenv("AUTOCHART_CSV")
        assumeTrue(path != null)
        val lines = File(path!!).readLines()
        val header = lines.first().split(',')
        val joints = Joint.entries.filter { "${it.name}_x" in header }
        val frames = lines.drop(1).map { line ->
            val v = line.split(',')
            val col = { name: String -> v[header.indexOf(name)].toFloat() }
            PoseFrame(
                // PoseFrame은 거울(화면) 기준이라 반전 안 된 영상 좌표는 x를 뒤집는다. 관절 이름(사용자 몸 기준)은 그대로다.
                landmarks = joints.associateWith { Landmark(1f - col("${it.name}_x"), col("${it.name}_y"), col("${it.name}_l")) }
                    .filterValues { it.likelihood >= 0.5f },
                imageWidth = v[1].toInt(), imageHeight = v[2].toInt(), timestampMs = v[0].toLong(),
                detection = DetectionState.DETECTED,
            )
        }
        val g = generateChart(frames.toAngleSamples(), "video")
        if (g == null) return println("AUTOCHART frames=${frames.size} notfound")
        println("AUTOCHART frames=${frames.size}")
        println("AUTOCHART items=${g.chart.items}")
        g.poses.forEach { println("AUTOCHART pose ${it.id} ${it.targetAngles.mapValues { (_, a) -> a.toInt() }}") }
        g.poses.forEach { println("AUTOCHART bones ${it.id} ${it.boneDirections.entries.joinToString(";") { (b, d) -> "${b.name}=${d.toInt()}" }}") }
    }
}
