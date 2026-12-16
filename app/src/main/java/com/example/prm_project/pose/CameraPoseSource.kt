package com.example.prm_project.pose

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import android.util.Log
import androidx.camera.core.ImageAnalysis
import com.example.prm_project.model.DetectionState
import com.example.prm_project.model.PoseFrame
import com.example.prm_project.BuildConfig
import com.google.mediapipe.framework.image.BitmapExtractor
import com.google.mediapipe.framework.image.ByteBufferExtractor
import java.nio.ByteOrder
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.MPImage
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarkerResult
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlin.math.min

/**
 * 전면 카메라 분석 프레임에서 포즈를 찾아 [PoseFrame]으로 내보내는 실제 [PoseSource].
 *
 * MediaPipe Pose Landmarker(full)를 LIVE_STREAM 모드로 돌린다(#18). [analyzer]를 [PoseCameraView]에 넘기면
 * 미리보기와 같은 카메라에서 프레임을 받는다. 다 쓰면 [close]한다.
 *
 * ```
 * val source = CameraPoseSource(context)
 * PoseCameraView(source.frames, analyzer = source.analyzer)
 * ```
 *
 * - [PoseFrame.timestampMs]: 프레임을 받은 순간의 [clock](elapsedRealtime). CameraX 타임스탬프는 기기마다 기준이 달라 쓰지 않는다.
 * - 좌표: 비트맵을 `rotationDegrees`만큼 먼저 돌려서 넣는다(MediaPipe Android 샘플 방식). 결과 좌표가 이미 똑바로 선
 *   이미지 기준이므로 [FrameMapper]에는 회전 0과 돌린 비트맵 크기를 넘기고, 거울 반전만 한다. 회전값을 결과 콜백에서
 *   다시 읽지 않으므로 처리 중에 기기를 돌려도 프레임마다 크기가 맞는다(#81 리뷰 1·2번).
 * - 아래 연장: 돌린 비트맵 아래에 여백을 붙여 넣는다([FramePadding], [LimbExtender]). 직전 결과의 관절과 사람 영역
 *   마스크로 잘린 팔다리를 일정한 두께로 축 방향대로 늘리고, 배경은 가장자리 줄을 늘린다. 결과는 원래 크기 기준으로
 *   되돌리므로 [PoseFrame] 좌표와 크기는 카메라 이미지 그대로다.
 * - 감지 상태: [DetectionClassifier]가 정한다. 처리가 밀리면 오래된 프레임은 버린다.
 * - 감지 오류: 직전 프레임을 [DetectionState.SOFTWARE_LOSS]로 한 번 더 내보낸다. 그대로 두면 새 프레임이 오지 않아
 *   마지막 DETECTED 자세로 판정이 계속된다(#81 리뷰).
 * - 지연 로그: 기본은 꺼져 있다. `adb shell setprop log.tag.CameraPoseSource DEBUG`로 켠다.
 */
class CameraPoseSource(
    context: Context,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
) : PoseSource, AutoCloseable {

    private val output = MutableSharedFlow<PoseFrame>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    override val frames: Flow<PoseFrame> = output

    private var classifier = DetectionClassifier() // 결과 콜백 스레드 하나에서만 쓰고 바꾼다
    private var lastResultMs = -1L // 결과 콜백 스레드 하나에서만 쓴다
    private val closed = AtomicBoolean(false)
    @Volatile private var lastFrame: PoseFrame? = null
    private var lastTimestampMs = -1L
    @Volatile private var limbGuide: LimbGuide? = null // 결과 콜백이 쓰고 다음 분석 프레임이 읽는다
    private val extender = LimbExtender() // 분석 스레드에서만 쓴다
    private val recorderLock = Any()
    @Volatile private var recorder = PoseInputRecorder.createIfEnabled(context, BuildConfig.DEBUG) // 테스트용 입력 녹화
    @Volatile private var cameraRecorder = PoseInputRecorder.createCameraIfEnabled(context, BuildConfig.DEBUG) // 카메라 원본

    /** 분석 스레드에서 똑바로 돌린(거울 반전 전) 카메라 프레임을 받는다. 클립 녹화에 쓴다. */
    @Volatile var onCameraFrame: ((Bitmap) -> Unit)? = null

    private val landmarker = PoseLandmarker.createFromOptions(
        context,
        PoseLandmarker.PoseLandmarkerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath(MODEL).build())
            .setRunningMode(RunningMode.LIVE_STREAM)
            .setNumPoses(1)
            .setOutputSegmentationMasks(true) // 잘린 팔다리를 윤곽 따라 늘리는 데 쓴다
            .setResultListener(::onResult)
            .setErrorListener(::onError)
            .build(),
    )

    /** 분석 프레임을 똑바로 돌린 비트맵으로 복사하고 바로 닫는다(닫지 않으면 다음 프레임이 오지 않는다). */
    val analyzer = ImageAnalysis.Analyzer { proxy ->
        val timestampMs = clock()
        val camera = proxy.use { it.toBitmap().rotated(it.imageInfo.rotationDegrees) }
        if (closed.get() || timestampMs <= lastTimestampMs) return@Analyzer // MediaPipe는 시각이 늘어나야 한다
        cameraRecorder?.let { recordCamera(it, camera) }
        val (bitmap, _) = extender.extend(camera, limbGuide)
        lastTimestampMs = timestampMs
        onCameraFrame?.invoke(bitmap)
        try {
            landmarker.detectAsync(BitmapImageBuilder(bitmap).build(), timestampMs)
        } catch (error: RuntimeException) {
            // 확인과 호출 사이에 close()가 끼면 MediaPipe가 "graph hasn't been started"를 던진다. 닫는 중이면 무시한다.
            if (!closed.get()) throw error
        }
    }

    private fun onResult(result: PoseLandmarkerResult, input: MPImage) {
        if (closed.get()) return
        // 여백을 붙인 이미지라 원래 크기로 매퍼를 만들고 좌표에서 여백을 뺀다. 여백에 찍힌 관절은 0~1을 벗어난다.
        val width = FramePadding.originalWidth(input.width)
        val height = FramePadding.originalHeight(input.height)
        val pad = FramePadding.of(width, height)
        val mapper = FrameMapper(width, height, rotationDegrees = 0, mirror = true)
        val padded = rawLandmarks(result, input.width, input.height)
        limbGuide = limbGuideOf(result, padded)
        recorder?.let { record(it, input, padded, pad, width, height) }
        val raw = padded.map { it.copy(x = it.x - pad.left, y = it.y - pad.top) }
        val timestampMs = result.timestampMs()
        if (isReconnect(lastResultMs, timestampMs)) {
            // 카메라가 꺼졌다 다시 연결됐다. 꺼지기 전 관절로 SOFTWARE_LOSS를 내지 않도록 처음부터 센다(#81 리뷰).
            classifier = DetectionClassifier()
            lastFrame = null
        }
        lastResultMs = timestampMs
        if (Log.isLoggable(TAG, Log.DEBUG)) Log.d(TAG, "latency=${clock() - timestampMs}ms") // 받은 순간부터 결과까지
        val mapped = mapper.map(raw) // 신뢰도로 거르기 전 전체 관절. 표시용 발목에도 쓴다
        val classified = classifier.classify(mapped, timestampMs)
        emit(
            PoseFrame(
                classified.landmarks, mapper.imageWidth, mapper.imageHeight, timestampMs, classified.state,
                classified.outOfFrame, classified.lowConfidence, classified.edge,
                estimated = AnkleEstimate.missing(classified.landmarks, mapped),
            ),
        )
    }

    /** 테스트용 카메라 원본 녹화(분석 스레드). 실패하면 이 녹화만 끈다. */
    private fun recordCamera(recorder: PoseInputRecorder, camera: android.graphics.Bitmap) = synchronized(recorderLock) {
        if (closed.get()) return@synchronized
        try {
            recorder.record(camera)
        } catch (error: RuntimeException) {
            Log.e(PoseInputRecorder.TAG, "camera recording failed", error)
            cameraRecorder = null
        }
    }

    /** 테스트용 녹화. 녹화가 실패해도 포즈 인식은 멈추지 않게 녹화만 끈다. */
    private fun record(recorder: PoseInputRecorder, input: MPImage, raw: List<RawLandmark>, pad: Padding, width: Int, height: Int) =
        synchronized(recorderLock) {
            if (closed.get()) return@synchronized
            try {
                val bounds = android.graphics.Rect(pad.left, pad.top, pad.left + width, pad.top + height)
                recorder.record(BitmapExtractor.extract(input), raw.map { it.x to it.y }, raw.map { it.likelihood }, bounds)
            } catch (error: RuntimeException) {
                Log.e(PoseInputRecorder.TAG, "recording failed", error)
                this.recorder = null
            }
        }

    private fun onError(error: RuntimeException) {
        Log.e(TAG, "pose detection failed", error)
        if (closed.get()) return
        val last = lastFrame ?: return // 아직 한 프레임도 없으면 내보낼 크기를 모른다
        emit(last.copy(timestampMs = clock(), detection = DetectionState.SOFTWARE_LOSS))
    }

    private fun emit(frame: PoseFrame) {
        lastFrame = frame
        output.tryEmit(frame)
    }

    /** 두 번 불러도 한 번만 닫는다. 닫은 뒤에 오는 분석 프레임과 결과는 버린다. */
    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        landmarker.close()
        synchronized(recorderLock) {
            listOfNotNull(recorder, cameraRecorder).forEach { r ->
                runCatching { r.close() }.onFailure { Log.e(PoseInputRecorder.TAG, "closing recording failed", it) }
            }
            recorder = null
            cameraRecorder = null
        }
    }

    private companion object {
        const val TAG = "CameraPoseSource"
        const val MODEL = "pose_landmarker_full.task"
    }
}

/** 카메라를 다시 연결했다고 볼 결과 간격. 분석은 초당 수십 장이라 이만큼 비면 카메라가 꺼져 있던 것이다. */
internal const val RECONNECT_GAP_MS = 1000L

/** 직전 결과([previousMs], 없으면 음수)와 이번 결과 사이가 [RECONNECT_GAP_MS]를 넘으면 새 연결이다. */
internal fun isReconnect(previousMs: Long, timestampMs: Long): Boolean =
    previousMs >= 0 && timestampMs - previousMs > RECONNECT_GAP_MS

/** CameraX `rotationDegrees`만큼 시계 방향으로 돌린 비트맵. 0이면 그대로 돌려준다. */
private fun Bitmap.rotated(degrees: Int): Bitmap =
    if (degrees == 0) this
    else Bitmap.createBitmap(this, 0, 0, width, height, Matrix().apply { postRotate(degrees.toFloat()) }, true)

/** MediaPipe 결과 첫 사람의 33점을 입력 이미지([width]×[height]) 픽셀 좌표로 바꾼다. */
internal fun rawLandmarks(result: PoseLandmarkerResult, width: Int, height: Int): List<RawLandmark> =
    result.landmarks().firstOrNull().orEmpty().mapIndexed { index, point ->
        // presence: 화면 안일 확률, visibility: 가려지지 않았을 확률. 둘 다 높아야 "화면 안에 보인다"
        val likelihood = min(point.presence().orElse(0f), point.visibility().orElse(0f))
        RawLandmark(index, point.x() * width, point.y() * height, likelihood)
    }

/** 다음 프레임 연장에 쓸 사람 영역 마스크와 관절(여백 붙인 이미지 픽셀). 마스크가 없으면 null이라 배경만 늘린다. */
internal fun limbGuideOf(result: PoseLandmarkerResult, raw: List<RawLandmark>): LimbGuide? {
    val mask = result.segmentationMasks().orElse(null)?.firstOrNull() ?: return null
    val buffer = ByteBufferExtractor.extract(mask).order(ByteOrder.nativeOrder()).asFloatBuffer()
    val values = FloatArray(buffer.remaining()).also { buffer.get(it) }
    if (values.size != mask.width * mask.height) return null
    return LimbGuide(mask.width, mask.height, values, raw.associate { it.index to (it.x to it.y) })
}
