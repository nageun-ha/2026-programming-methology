package com.example.prm_project.clip

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import androidx.compose.ui.graphics.toArgb
import com.example.prm_project.battle.OpponentPose
import com.example.prm_project.model.DetectionState
import com.example.prm_project.model.Joint
import com.example.prm_project.pose.FitCenter
import com.example.prm_project.model.ExercisePhase
import com.example.prm_project.model.ExerciseState
import com.example.prm_project.model.PoseFrame
import com.example.prm_project.pose.BONES
import com.example.prm_project.ui.theme.DarkGradeColors
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.min

/**
 * 대결 중 클립에 함께 그릴 상대 자세. 대결 운동 화면이 넣고, 화면을 나가면 [clear]한다.
 * 비어 있으면(혼자 운동하기) 상대 창을 그리지 않는다.
 */
object ClipOpponent {
    @Volatile var current: Pair<String, OpponentPose>? = null
        private set

    fun update(label: String, pose: OpponentPose) {
        current = label to pose
    }

    fun clear() {
        current = null
    }
}

/**
 * 운동 장면을 쇼츠용 세로 영상(720×1280, H.264 MP4, 소리 없음)으로 [file]에 녹화한다.
 *
 * 카메라 프레임을 미리보기처럼 거울로 뒤집어 그리고, 그 위에 내 스켈레톤·판정 등급·콤보를 겹친다.
 * 대결이면 [ClipOpponent]의 상대 자세를 오른쪽 위 작은 창에 함께 그린다.
 * 인코딩은 자기 스레드에서 하고, 앞 프레임을 그리는 중이면 새 프레임은 버려 포즈 인식을 늦추지 않는다.
 *
 * [start] 뒤 [offer]로 카메라 프레임을, [pose]·[state]로 겹칠 내용을 넣는다. [stop]하면 파일을 닫고
 * [LatestClip]에 알린다. [close]는 [stop] 없이 부르면(운동을 그만두면) 녹화한 파일을 지운다.
 */
class ClipRecorder(private val file: File) : AutoCloseable {
    init {
        LatestClip.begin(file)
    }

    @Volatile var pose: PoseFrame? = null
    @Volatile var state: ExerciseState? = null

    private val executor = Executors.newSingleThreadExecutor()
    private val busy = AtomicBoolean(false)
    private val started = AtomicBoolean(false)
    private val ended = AtomicBoolean(false) // 더 그리지 않는다(끝났거나 인코더가 깨졌다)
    private val finished = AtomicBoolean(false) // 파일 닫기를 한 번만 맡긴다
    private var lastOfferMs = 0L // 분석 스레드에서만 쓴다
    private var encoder: Encoder? = null // 아래는 인코딩 스레드에서만 쓴다
    private var recordingFailed = false
    private var shownBeat = -1
    private var shownAtMs = 0L
    private var opponentSequence = -1
    private var opponentAtMs = 0L

    /** 녹화를 시작한다. 두 번째부터는 무시한다. */
    @Synchronized
    fun start() {
        if (executor.isShutdown || !started.compareAndSet(false, true)) return
    }

    /** 카메라 분석 스레드에서 똑바로 돌린 프레임을 넘긴다. 초당 [FPS]장까지만 그린다. */
    @Synchronized
    fun offer(camera: Bitmap) {
        val now = SystemClock.elapsedRealtime()
        if (!started.get() || ended.get() || now - lastOfferMs < 1000 / FPS) return
        if (!busy.compareAndSet(false, true)) return
        lastOfferMs = now
        executor.execute {
            try {
                if (!ended.get()) draw(camera)
            } catch (error: Exception) { // 파일을 못 여는 IOException도 앱을 끄지 않게 잡는다
                Log.e(TAG, "clip frame failed", error)
                recordingFailed = true
                ended.set(true) // 인코더가 깨졌으면 더 그리지 않는다. 지금까지 쓴 부분은 stop에서 닫는다.
            } finally {
                busy.set(false)
            }
        }
    }

    /** 녹화를 마치고 파일을 닫는다. 닫히면 [LatestClip]이 [ClipStatus.Ready]가 된다. */
    @Synchronized
    fun stop() = end(keep = true)

    /** 녹화 중이었다면 파일을 지우고 스레드를 정리한다. */
    @Synchronized
    override fun close() {
        end(keep = false)
        executor.shutdown()
    }

    private fun end(keep: Boolean) {
        if (!started.get() || !finished.compareAndSet(false, true)) return
        ended.set(true)
        if (keep) LatestClip.update(file, ClipStatus.Finishing)
        executor.execute {
            val written = runCatching { encoder?.finish() != null }
                .onFailure { Log.e(TAG, "closing clip failed", it) }
                .getOrDefault(false) && !recordingFailed
            encoder = null
            if (!(keep && written && LatestClip.update(file, ClipStatus.Ready(file)))) {
                file.delete()
                if (keep && !written) LatestClip.update(file, ClipStatus.Failed)
            }
        }
    }

    private fun draw(camera: Bitmap) {
        val current = encoder ?: run { file.parentFile?.mkdirs(); Encoder(file) }.also { encoder = it }
        current.draw { canvas -> paint(canvas, camera) }
    }

    private fun paint(canvas: Canvas, camera: Bitmap) {
        canvas.drawColor(BACKGROUND)
        canvas.drawText("POSE BEAT", WIDTH / 2f, 110f, TITLE)
        val scale = min(CAMERA_AREA.width() / camera.width, CAMERA_AREA.height() / camera.height)
        val w = camera.width * scale
        val h = camera.height * scale
        val dst = RectF(CAMERA_AREA.centerX() - w / 2, CAMERA_AREA.centerY() - h / 2, CAMERA_AREA.centerX() + w / 2, CAMERA_AREA.centerY() + h / 2)
        canvas.save()
        canvas.scale(-1f, 1f, dst.centerX(), dst.centerY()) // 미리보기처럼 거울로 보인다
        canvas.drawBitmap(camera, null, dst, BITMAP)
        canvas.restore()

        val now = SystemClock.elapsedRealtime()
        pose?.takeIf { now - it.timestampMs < STALE_MS }?.let { frame ->
            SKELETON.alpha = if (frame.detection == DetectionState.DETECTED) 255 else 80
            drawBones(canvas, frame.landmarks.mapValues { (_, it) -> dst.left + it.x * dst.width() to dst.top + it.y * dst.height() }, SKELETON, 10f)
        }
        ClipOpponent.current?.let { (label, opponent) -> paintOpponent(canvas, label, opponent, now) }

        val current = state ?: return
        val result = current.lastResult
        if (result != null && result.beatIndex != shownBeat) {
            shownBeat = result.beatIndex
            shownAtMs = now
        }
        if (result != null && current.phase == ExercisePhase.PLAYING && now - shownAtMs < GRADE_MS) {
            GRADE.color = DarkGradeColors.of(result.grade).toArgb()
            canvas.drawText(result.grade.name, WIDTH / 2f, CAMERA_AREA.top + 140f, GRADE)
        }
        val footer = when {
            current.phase == ExercisePhase.REST -> "REST"
            current.combo > 0 -> "${current.combo} COMBO"
            else -> null
        }
        footer?.let { canvas.drawText(it, WIDTH / 2f, HEIGHT - 70f, FOOTER) }
    }

    /** 대결 화면처럼 오른쪽 위 작은 창에 상대 자세를 그린다. 새 자세가 [STALE_MS] 넘게 안 오면 흐리게 그린다. */
    private fun paintOpponent(canvas: Canvas, label: String, opponent: OpponentPose, now: Long) {
        canvas.drawRoundRect(OPPONENT_WINDOW, 24f, 24f, OPPONENT_BACKGROUND)
        canvas.drawRoundRect(OPPONENT_WINDOW, 24f, 24f, OPPONENT_BORDER)
        canvas.drawText(label, OPPONENT_WINDOW.left + 18f, OPPONENT_WINDOW.top + 40f, OPPONENT_LABEL)
        if (opponent !is OpponentPose.Shown) {
            val message = if (opponent == OpponentPose.NotShared) "자세 공유 안 함" else "상대 자세를 기다리는 중"
            canvas.drawText(message, OPPONENT_WINDOW.centerX(), OPPONENT_WINDOW.centerY(), OPPONENT_MESSAGE)
            return
        }
        if (opponent.sequence != opponentSequence) {
            opponentSequence = opponent.sequence
            opponentAtMs = now
        }
        val pose = opponent.pose
        val area = RectF(OPPONENT_WINDOW).apply { inset(12f, 12f) }
        val fit = FitCenter(pose.imageWidth, pose.imageHeight, area.width(), area.height())
        OPPONENT_SKELETON.alpha = if (now - opponentAtMs > STALE_MS * 2) 90 else 255
        val points = pose.points.mapValues { (_, it) -> fit.toView(it.x, it.y).let { p -> area.left + p.x to area.top + p.y } }
        drawBones(canvas, points, OPPONENT_SKELETON, 7f)
    }

    private fun drawBones(canvas: Canvas, points: Map<Joint, Pair<Float, Float>>, paint: Paint, radius: Float) {
        for ((a, b) in BONES) {
            val (x1, y1) = points[a] ?: continue
            val (x2, y2) = points[b] ?: continue
            canvas.drawLine(x1, y1, x2, y2, paint)
        }
        points.values.forEach { (x, y) -> canvas.drawCircle(x, y, radius, paint) }
    }

    /** 표면 입력으로 받은 그림을 H.264로 인코딩해 MP4에 쓴다. 시각은 그린 순간 기준이라 실제 속도로 재생된다. */
    private class Encoder(file: File) {
        private val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        private val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        private val info = MediaCodec.BufferInfo()
        private var track = -1
        private val surface: Surface

        init {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, WIDTH, HEIGHT).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, 6_000_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            surface = codec.createInputSurface()
            codec.start()
        }

        fun draw(paint: (Canvas) -> Unit) {
            val canvas = surface.lockHardwareCanvas()
            try { paint(canvas) } finally { surface.unlockCanvasAndPost(canvas) }
            drain(endOfStream = false)
        }

        /** 파일을 닫는다. 한 프레임도 쓰지 못했으면 null을 돌려준다. */
        fun finish(): Unit? {
            try {
                codec.signalEndOfInputStream()
                drain(endOfStream = true)
            } finally {
                codec.stop(); codec.release(); surface.release()
                if (track >= 0) muxer.stop()
                muxer.release()
            }
            return if (track >= 0) Unit else null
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

    private companion object {
        const val TAG = "ClipRecorder"
        const val WIDTH = 720
        const val HEIGHT = 1280
        const val FPS = 30
        const val STALE_MS = 500L // 이보다 오래된 자세는 그리지 않는다
        const val GRADE_MS = 700L // 판정 등급을 보여 주는 시간
        val CAMERA_AREA = RectF(0f, 180f, WIDTH.toFloat(), HEIGHT - 140f)
        const val BACKGROUND = 0xFF000000.toInt()
        val BITMAP = Paint(Paint.FILTER_BITMAP_FLAG)
        val SKELETON = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF00E676.toInt(); strokeWidth = 8f }
        val TITLE = text(64f, 0xFFB8FF00.toInt())
        val GRADE = text(96f, 0xFFFFFFFF.toInt()).apply { setShadowLayer(12f, 0f, 0f, 0xFF000000.toInt()) }
        val FOOTER = text(52f, 0xFFFFFFFF.toInt())
        val OPPONENT_WINDOW = RectF(WIDTH - 24f - 240f, CAMERA_AREA.top + 190f, WIDTH - 24f, CAMERA_AREA.top + 190f + 320f)
        val OPPONENT_BACKGROUND = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xB3000000.toInt() }
        val OPPONENT_BORDER = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66FFFFFF; style = Paint.Style.STROKE; strokeWidth = 2f }
        val OPPONENT_SKELETON = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFB300.toInt(); strokeWidth = 6f }
        val OPPONENT_LABEL = text(28f, 0xFFFFFFFF.toInt()).apply { textAlign = Paint.Align.LEFT }
        val OPPONENT_MESSAGE = text(22f, 0xFFFFFFFF.toInt())

        fun text(size: Float, color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            this.color = color
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
    }
}
