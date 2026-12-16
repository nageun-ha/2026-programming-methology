package com.example.prm_project.pose

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.prm_project.judge.GuidePoseBuilder
import com.example.prm_project.model.DetectionState
import com.example.prm_project.model.PoseFrame
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 테스트용: 녹화한 카메라 원본을 [CameraPoseSource]와 같은 순서(아래 연장 → MediaPipe → 매퍼 → 감지 분류 → 추정 발목)로
 * [PoseFrame]으로 만들고, 추정 발목이 나온 장면을 앱의 [SkeletonOverlay]로 카메라 화면(거울) 위에 그려 PNG로 남긴다.
 *
 * 출력: `files/replay/overlay/frame_<번호>.png`, 요약 `files/replay/overlay/summary.txt`
 */
@RunWith(AndroidJUnit4::class)
class SkeletonOverlayReplayTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun drawEstimatedAnkleScenes() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val input = File(context.getExternalFilesDir(null), "pose_camera").listFiles()?.maxByOrNull { it.lastModified() }
        assumeTrue("no camera recording", input != null)

        val landmarker = PoseLandmarker.createFromOptions(
            context,
            PoseLandmarker.PoseLandmarkerOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetPath("pose_landmarker_full.task").build())
                .setRunningMode(RunningMode.VIDEO)
                .setNumPoses(1)
                .setOutputSegmentationMasks(true)
                .build(),
        )
        val retriever = MediaMetadataRetriever().apply { setDataSource(input!!.path) }
        val frames = ArrayList<PoseFrame>()
        try {
            val extender = LimbExtender()
            val classifier = DetectionClassifier()
            var guide: LimbGuide? = null
            val count = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)!!.toInt()
            for (start in 0 until count step BATCH) {
                retriever.getFramesAtIndex(start, minOf(BATCH, count - start)).forEachIndexed { offset, camera ->
                    val ts = (start + offset) * FRAME_MS
                    val (extended, pad) = extender.extend(camera, guide)
                    val result = landmarker.detectForVideo(BitmapImageBuilder(extended).build(), ts)
                    val padded = rawLandmarks(result, extended.width, extended.height)
                    guide = limbGuideOf(result, padded)
                    val raw = padded.map { it.copy(x = it.x - pad.left, y = it.y - pad.top) }
                    val mapper = FrameMapper(camera.width, camera.height, rotationDegrees = 0, mirror = true)
                    val mapped = mapper.map(raw)
                    val c = classifier.classify(mapped, ts)
                    frames += PoseFrame(
                        c.landmarks, camera.width, camera.height, ts, c.state, c.outOfFrame, c.lowConfidence, c.edge,
                        estimated = AnkleEstimate.missing(c.landmarks, mapped),
                    )
                }
            }
        } finally {
            landmarker.close()
        }

        val detected = frames.indices.filter { frames[it].detection == DetectionState.DETECTED }
        val estimated = detected.filter { frames[it].estimated.isNotEmpty() }
        val onScreen = estimated.filter { i -> frames[i].estimated.values.any { it.y in 0f..1f } }
        // 추정 발목이 화면 안에 보이는 장면 위주로 고르게 4장, 없으면 화면 밖 장면도 쓴다
        val picks = (spread(onScreen, 4) + spread(estimated - onScreen.toSet(), 1)).distinct()

        val out = File(context.filesDir, "replay/overlay").apply { mkdirs() }
        val shown = mutableStateOf<Pair<Bitmap, PoseFrame>?>(null)
        compose.setContent {
            Box(Modifier.size(360.dp, 640.dp).background(Color.Black)) {
                shown.value?.let { (bitmap, frame) ->
                    // 앱 미리보기처럼 거울로 보여 준다
                    Image(bitmap.asImageBitmap(), null, Modifier.fillMaxSize().graphicsLayer(scaleX = -1f), contentScale = ContentScale.Fit)
                    SkeletonOverlay(frame, null, GuidePoseBuilder(), Modifier.fillMaxSize())
                }
            }
        }
        picks.forEach { i ->
            shown.value = retriever.getFrameAtIndex(i)!! to frames[i]
            compose.waitForIdle()
            val image = compose.onRoot().captureToImage().asAndroidBitmap()
            File(out, "frame_$i.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        // 전체 프레임을 앱 화면 그대로 영상으로도 남긴다: files/replay/overlay_video/
        val video = PoseInputRecorder(File(context.filesDir, "replay/overlay_video"))
        try {
            for (start in frames.indices step BATCH) {
                retriever.getFramesAtIndex(start, minOf(BATCH, frames.size - start)).forEachIndexed { offset, camera ->
                    shown.value = camera to frames[start + offset]
                    compose.waitForIdle()
                    video.record(compose.onRoot().captureToImage().asAndroidBitmap())
                }
            }
        } finally {
            video.close()
        }
        retriever.release()
        File(out, "summary.txt").writeText(
            "frames=${frames.size} detected=${detected.size} estimated=${estimated.size} onScreen=${onScreen.size}\n" +
                "picks=${picks.joinToString()}\n" +
                picks.joinToString("\n") { i -> "frame $i: estimated=${frames[i].estimated.keys} y=${frames[i].estimated.values.map { "%.2f".format(it.y) }}" } + "\n",
        )
    }

    private fun spread(items: List<Int>, n: Int): List<Int> =
        if (items.size <= n) items else (0 until n).map { items[(it * (items.size - 1)) / maxOf(1, n - 1)] }

    private companion object {
        const val BATCH = 30
        const val FRAME_MS = 33L
    }
}
