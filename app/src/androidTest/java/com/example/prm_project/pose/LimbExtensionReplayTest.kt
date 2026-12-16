package com.example.prm_project.pose

import android.graphics.Rect
import android.media.MediaMetadataRetriever
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 테스트용: 녹화한 카메라 원본(선·점 없음)을 다시 [LimbExtender] → MediaPipe에 넣어 결과를 영상으로 남긴다.
 * 판정 기준이 아니라 눈으로 확인하는 도구라 입력 영상이 없으면 건너뛴다.
 *
 * 입력: 앱이 `log.tag.PoseCameraRecorder`로 녹화한 `files/pose_camera/` 안 가장 최근 영상([PoseInputRecorder] 참고).
 * 출력(앱 내부 저장소 `files/replay/`):
 * - `extended/`: MediaPipe에 넣은 연장 이미지 그대로
 * - `annotated/`: 같은 이미지에 관절 점과 원래 이미지 자리(노란 사각형)를 그린 것
 *
 * ```
 * ./gradlew :app:installDebug :app:installDebugAndroidTest   (connectedAndroidTest는 끝나면 앱과 결과를 지운다)
 * adb shell am instrument -w -e class com.example.prm_project.pose.LimbExtensionReplayTest com.example.prm_project.test/androidx.test.runner.AndroidJUnitRunner
 * adb shell run-as com.example.prm_project ls -t files/replay/extended
 * adb exec-out run-as com.example.prm_project cat files/replay/extended/<파일> > extended.mp4
 * ```
 */
@RunWith(AndroidJUnit4::class)
class LimbExtensionReplayTest {

    @Test
    fun replayCameraRecording() {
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
        val out = File(context.filesDir, "replay")
        val clean = PoseInputRecorder(File(out, "extended"))
        val annotated = PoseInputRecorder(File(out, "annotated"))
        val extender = LimbExtender()
        val retriever = MediaMetadataRetriever().apply { setDataSource(input!!.path) }
        try {
            val count = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)!!.toInt()
            var guide: LimbGuide? = null
            for (start in 0 until count step BATCH) {
                retriever.getFramesAtIndex(start, minOf(BATCH, count - start)).forEachIndexed { offset, camera ->
                    val (extended, pad) = extender.extend(camera, guide)
                    val result = landmarker.detectForVideo(BitmapImageBuilder(extended).build(), (start + offset) * FRAME_MS)
                    val raw = rawLandmarks(result, extended.width, extended.height)
                    guide = limbGuideOf(result, raw)
                    clean.record(extended)
                    val bounds = Rect(pad.left, pad.top, pad.left + camera.width, pad.top + camera.height)
                    annotated.record(extended, raw.map { it.x to it.y }, raw.map { it.likelihood }, bounds)
                }
            }
        } finally {
            clean.close()
            annotated.close()
            retriever.release()
            landmarker.close()
        }
    }

    private companion object {
        const val BATCH = 30
        const val FRAME_MS = 33L
    }
}
