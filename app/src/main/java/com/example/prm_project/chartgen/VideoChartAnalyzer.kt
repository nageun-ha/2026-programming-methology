package com.example.prm_project.chartgen

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.example.prm_project.model.DetectionState
import com.example.prm_project.model.Landmark
import com.example.prm_project.model.PoseFrame
import com.example.prm_project.pose.BLAZE_POSE_JOINTS
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** 영상 분석 기준값. */
object VideoChartLimits {
    /** 초당 분석 프레임. 원본이 30·60fps여도 15fps로 솎는다(박자 1초에 15장이면 핵심 자세를 잡기에 충분). */
    const val FPS = 15

    /** 앞에서부터 이 길이까지만 분석한다. 프레임마다 디코딩·추론해 폰에서 영상 길이의 1~3배가 걸린다. */
    const val MAX_MS = 60_000L

    /** 디코딩한 프레임의 긴 변(px). 추론은 어차피 작은 입력을 쓰므로 크게 꺼낼 필요가 없다. */
    const val FRAME_SIDE = 640

    /** 이보다 신뢰도가 낮은 관절은 각도 계산에서 뺀다(VideoCsvChartTest와 같은 값). */
    const val MIN_LIKELIHOOD = 0.5f
}

/**
 * 갤러리 영상을 기기 안에서 분석해 채보를 만든다. 영상과 관절 좌표는 기기 밖으로 보내지 않는다.
 *
 * MediaMetadataRetriever로 [VideoChartLimits.FPS]마다 프레임을 꺼내 PoseLandmarker(VIDEO 모드, 3명)로 관절을 찾고,
 * [trackOnePerson]으로 주인공 한 사람만 남긴 뒤 [generateChart]에 넘긴다. 좌표는 카메라 화면처럼 거울 기준으로 뒤집는다.
 *
 * @param onProgress 0~1. 분석 스레드에서 부른다.
 * @return 핵심 자세를 못 찾으면 null
 */
suspend fun analyzeVideo(context: Context, uri: Uri, chartId: String, onProgress: (Float) -> Unit): GeneratedChart? =
    withContext(Dispatchers.Default) {
        val retriever = MediaMetadataRetriever()
        val landmarker = PoseLandmarker.createFromOptions(
            context,
            PoseLandmarker.PoseLandmarkerOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetPath("pose_landmarker_full.task").build())
                .setRunningMode(RunningMode.VIDEO)
                .setNumPoses(3)
                .build(),
        )
        try {
            retriever.setDataSource(context, uri)
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val end = min(duration, VideoChartLimits.MAX_MS)
            val frames = mutableListOf<List<PoseFrame>>()
            for (t in 0L until end step 1000L / VideoChartLimits.FPS) {
                ensureActive()
                val side = VideoChartLimits.FRAME_SIDE
                val raw = retriever.getScaledFrameAtTime(t * 1000, MediaMetadataRetriever.OPTION_CLOSEST, side, side) ?: continue
                val bitmap = if (raw.config == Bitmap.Config.ARGB_8888) raw else raw.copy(Bitmap.Config.ARGB_8888, false)
                val result = landmarker.detectForVideo(BitmapImageBuilder(bitmap).build(), t)
                frames += result.landmarks().map { person ->
                    PoseFrame(
                        landmarks = BLAZE_POSE_JOINTS.mapNotNull { (index, joint) ->
                            val p = person.getOrNull(index) ?: return@mapNotNull null
                            // 갤러리 영상은 반전되지 않았으므로 x를 뒤집어 PoseFrame의 거울 기준에 맞춘다.
                            joint to Landmark(1f - p.x(), p.y(), min(p.presence().orElse(0f), p.visibility().orElse(0f)))
                        }.toMap(),
                        imageWidth = bitmap.width, imageHeight = bitmap.height, timestampMs = t, detection = DetectionState.DETECTED,
                    )
                }
                onProgress(t.toFloat() / end)
            }
            val samples = trackOnePerson(frames)
                .map { f -> f.copy(landmarks = f.landmarks.filterValues { it.likelihood >= VideoChartLimits.MIN_LIKELIHOOD }) }
                .toAngleSamples()
            generateChart(samples, chartId)
        } finally {
            landmarker.close()
            retriever.release()
        }
    }
