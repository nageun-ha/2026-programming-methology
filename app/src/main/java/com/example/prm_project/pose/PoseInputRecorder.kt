package com.example.prm_project.pose

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * 테스트용: MediaPipe에 넣은 이미지(아래로 연장한 이미지)를 MP4로 저장한다. 디버그 빌드에서만 쓴다.
 *
 * 켜기: `adb shell setprop log.tag.PoseInputRecorder DEBUG` 뒤 앱을 새로 켜고 운동 화면에 들어간다.
 * 화면을 나가 프레임이 1초 끊기면 파일이 닫힌다. 다시 들어가면 새 파일에 녹화한다.
 * 꺼내기: `adb pull /sdcard/Android/data/com.example.prm_project/files/pose_input/`
 *
 * 카메라 원본(연장 전, 선·점 없음)은 `log.tag.PoseCameraRecorder`를 DEBUG로 켜면 `files/pose_camera/`에 따로 녹화한다
 * ([createCameraIfEnabled]). 연장 방식을 바꿔 가며 다시 돌려 볼 입력으로 쓴다(LimbExtensionReplayTest).
 *
 * 프레임마다 앱 화면과 같은 뼈대(초록: 원래 화면 안·신뢰도 [DetectionThresholds.MIN_LIKELIHOOD] 이상이라 앱에 보이는 것,
 * 가는 빨강: MediaPipe는 냈지만 앱이 버리는 것, 하늘색: 앱이 그리는 추정 발목 [AnkleEstimate])와
 * 원래 이미지 경계(노란 사각형)를 겹쳐 그린다. 크기가 바뀌면(기기를 돌리면) 새 파일로 이어 녹화한다.
 * 한 스레드(결과 콜백)에서만 [record]하고, 닫기는 [CameraPoseSource]가 같은 잠금 안에서 부른다.
 */
internal class PoseInputRecorder(private val dir: File) {
    private var encoder: Encoder? = null
    private var lastRecordMs = 0L

    // 인식기는 앱이 끝날 때 닫혀서, 운동 화면을 나가 프레임이 끊기면 그때 파일을 닫는다(닫아야 재생된다).
    private val idle = Executors.newSingleThreadScheduledExecutor()
    private var idleCheck: ScheduledFuture<*>? = null

    @Synchronized
    fun record(
        image: Bitmap,
        points: List<Pair<Float, Float>> = emptyList(),
        likelihoods: List<Float> = emptyList(),
        bounds: android.graphics.Rect? = null, // 원래 이미지 자리. null이면 노란 사각형을 그리지 않는다
    ) {
        val width = image.width and 1.inv() // H.264는 짝수 크기만 받는다
        val height = image.height and 1.inv()
        val current = encoder?.takeIf { it.width == width && it.height == height } ?: run {
            encoder?.finish()
            dir.mkdirs()
            Encoder(File(dir, "${dir.name}_${System.currentTimeMillis()}.mp4"), width, height).also { encoder = it }
        }
        current.draw { canvas ->
            canvas.drawBitmap(image, 0f, 0f, null)
            bounds?.let { canvas.drawRect(it, BOUNDARY) }
            // 앱 화면처럼 그린다: 원래 화면 안에 있고 믿을 만한 관절만 초록 뼈대(앱에 보이는 것), 나머지는 가는 빨간 선(앱에서 버려짐)
            fun shown(i: Int): Boolean {
                if (i >= points.size || likelihoods[i] < DetectionThresholds.MIN_LIKELIHOOD) return false
                val (x, y) = points[i]
                return bounds == null || (x >= bounds.left && x <= bounds.right && y >= bounds.top && y <= bounds.bottom)
            }
            for ((a, b) in SKELETON) {
                if (a >= points.size || b >= points.size) continue
                val paint = if (shown(a) && shown(b)) SEEN else UNSURE
                canvas.drawLine(points[a].first, points[a].second, points[b].first, points[b].second, paint)
            }
            // 앱처럼 발목이 안 보이는 다리는 표시용 발목까지 하늘색으로 잇는다: MediaPipe 발목, 없으면 직선 추정([AnkleEstimate])
            for ((hip, knee, ankle) in listOf(Triple(23, 25, 27), Triple(24, 26, 28))) {
                if (!shown(hip) || !shown(knee) || shown(ankle)) continue
                if (ankle >= points.size && points[knee].second <= points[hip].second) continue
                val (x, y) = points.getOrNull(ankle) ?: AnkleEstimate.of(points[hip].first, points[hip].second, points[knee].first, points[knee].second)
                canvas.drawLine(points[knee].first, points[knee].second, x, y, ESTIMATED)
                canvas.drawCircle(x, y, 9f, ESTIMATED)
            }
            SKELETON_JOINTS.filter { it < points.size }.forEach { i ->
                canvas.drawCircle(points[i].first, points[i].second, if (shown(i)) 9f else 4f, if (shown(i)) SEEN else UNSURE)
            }
        }
        lastRecordMs = SystemClock.elapsedRealtime()
        idleCheck?.cancel(false)
        idleCheck = idle.schedule(::finishIfIdle, IDLE_MS, TimeUnit.MILLISECONDS)
    }

    @Synchronized
    private fun finishIfIdle() {
        if (SystemClock.elapsedRealtime() - lastRecordMs < IDLE_MS) return // 기다리는 사이 새 프레임이 들어왔다
        runCatching { finish() }.onFailure { Log.e(TAG, "closing recording failed", it) }
    }

    /** 지금 파일을 닫는다. 다음 [record]는 새 파일에 쓴다. */
    @Synchronized
    fun finish() {
        val current = encoder ?: return
        encoder = null
        current.finish()
    }

    /** 파일을 닫고 더 녹화하지 않는다. */
    fun close() {
        idle.shutdownNow()
        finish()
    }

    /** 표면 입력으로 받은 그림을 H.264로 인코딩해 MP4에 쓴다. */
    private class Encoder(private val file: File, val width: Int, val height: Int) {
        private val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        private val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        private val info = MediaCodec.BufferInfo()
        private var track = -1

        init {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, 4_000_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, 30)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        }

        private val surface = codec.createInputSurface().also { codec.start() }

        fun draw(paint: (android.graphics.Canvas) -> Unit) {
            val canvas = surface.lockHardwareCanvas()
            try { paint(canvas) } finally { surface.unlockCanvasAndPost(canvas) }
            drain(endOfStream = false)
        }

        fun finish() {
            codec.signalEndOfInputStream()
            drain(endOfStream = true)
            codec.stop(); codec.release(); surface.release()
            if (track >= 0) muxer.stop()
            muxer.release()
            Log.d(TAG, "saved ${file.path}")
        }

        private fun drain(endOfStream: Boolean) {
            while (true) {
                val index = codec.dequeueOutputBuffer(info, if (endOfStream) 10_000L else 0L)
                when {
                    index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        track = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                    }
                    index == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!endOfStream) return
                    index >= 0 -> {
                        val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                        if (!config && info.size > 0 && track >= 0) muxer.writeSampleData(track, codec.getOutputBuffer(index)!!, info)
                        codec.releaseOutputBuffer(index, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                    }
                }
            }
        }
    }

    companion object {
        const val TAG = "PoseInputRecorder"
        private const val IDLE_MS = 1000L

        /** 디버그 빌드에서 `log.tag.PoseInputRecorder`가 DEBUG로 켜져 있을 때만 만든다. */
        fun createIfEnabled(context: Context, debug: Boolean): PoseInputRecorder? =
            if (debug && Log.isLoggable(TAG, Log.DEBUG)) PoseInputRecorder(File(context.getExternalFilesDir(null), "pose_input")) else null

        /** 카메라 원본 녹화. 디버그 빌드에서 `log.tag.PoseCameraRecorder`가 DEBUG로 켜져 있을 때만 만든다. */
        fun createCameraIfEnabled(context: Context, debug: Boolean): PoseInputRecorder? =
            if (debug && Log.isLoggable(CAMERA_TAG, Log.DEBUG)) PoseInputRecorder(File(context.getExternalFilesDir(null), "pose_camera")) else null

        private const val CAMERA_TAG = "PoseCameraRecorder"

        private val SEEN = Paint().apply { color = Color.GREEN; strokeWidth = 8f }
        private val UNSURE = Paint().apply { color = Color.RED; strokeWidth = 2f }

        /** 앱 화면(PoseCameraView)과 같은 뼈대. BlazePose 번호. */
        private val SKELETON = listOf(11 to 12, 11 to 13, 13 to 15, 12 to 14, 14 to 16, 11 to 23, 12 to 24, 23 to 24, 23 to 25, 25 to 27, 24 to 26, 26 to 28)
        private val SKELETON_JOINTS = listOf(0) + SKELETON.flatMap { listOf(it.first, it.second) }.distinct()
        private val ESTIMATED = Paint().apply { color = Color.CYAN; strokeWidth = 8f }
        private val BOUNDARY = Paint().apply { color = Color.YELLOW; strokeWidth = 3f; style = Paint.Style.STROKE }
    }
}
