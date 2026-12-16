package com.example.prm_project.clip

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** 마지막 운동 클립의 상태. 결과 화면이 저장 버튼을 보여 줄지 정한다. */
sealed interface ClipStatus {
    /** 녹화한 클립이 없다. */
    data object None : ClipStatus

    /** 운동이 끝나 파일을 닫는 중이다. */
    data object Finishing : ClipStatus

    /** 녹화 또는 파일 마무리에 실패했다. */
    data object Failed : ClipStatus

    /** 앱 캐시에 있는 해당 운동의 클립. */
    data class Ready(val file: File) : ClipStatus
}

/** 마지막으로 녹화한 클립. [ClipRecorder]가 바꾸고 결과 화면이 읽는다. */
object LatestClip : ClipSessionState()

/** 현재 녹화 세션만 결과 상태를 바꿀 수 있도록 한다. */
open class ClipSessionState {
    private val _status = MutableStateFlow<ClipStatus>(ClipStatus.None)
    val status: StateFlow<ClipStatus> = _status
    private var current: File? = null

    /** 새 녹화 파일을 현재 세션에 연결한다. */
    @Synchronized
    internal fun begin(file: File) {
        current = file
        _status.value = ClipStatus.None
    }

    /** 현재 세션의 상태를 반영했는지 반환한다. */
    @Synchronized
    internal fun update(file: File, status: ClipStatus): Boolean {
        if (current != file) return false
        _status.value = status
        return true
    }

    /** 새 운동을 시작할 때 부른다. 카메라 없이 하는 운동(디버그 가짜 대결)에 이전 운동 클립이 뜨지 않게 한다. */
    @Synchronized
    fun reset() {
        current = null
        _status.value = ClipStatus.None
    }
}

private const val MIME = "video/mp4"
private const val ALBUM = "PoseBeat"

/** 갤러리에 저장한 클립 하나. */
data class SavedClip(val uri: Uri, val dateAddedSec: Long, val durationMs: Long)

/** 이 앱이 Movies/PoseBeat에 저장한 클립을 최근 것부터 돌려준다. IO 스레드에서 부른다. */
@Suppress("DEPRECATION") // Android 9 이하는 DATA 경로로 찾는다
fun savedClips(context: Context): List<SavedClip> {
    val collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
    val (selection, arg) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        "${MediaStore.Video.Media.RELATIVE_PATH} LIKE ?" to "${Environment.DIRECTORY_MOVIES}/$ALBUM%"
    } else {
        "${MediaStore.Video.Media.DATA} LIKE ?" to "%/${Environment.DIRECTORY_MOVIES}/$ALBUM/%"
    }
    val columns = arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DATE_ADDED, MediaStore.Video.Media.DURATION)
    val order = "${MediaStore.Video.Media.DATE_ADDED} DESC"
    return context.contentResolver.query(collection, columns, selection, arrayOf(arg), order)?.use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                add(SavedClip(ContentUris.withAppendedId(collection, cursor.getLong(0)), cursor.getLong(1), cursor.getLong(2)))
            }
        }
    }.orEmpty()
}

/** 저장한 클립을 동영상 앱으로 연다. */
fun playClip(context: Context, uri: Uri) {
    context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, MIME).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
}

/**
 * [file]을 갤러리의 Movies/PoseBeat에 복사하고 공유에 쓸 content Uri를 돌려준다. IO 스레드에서 부른다.
 * Android 9 이하는 WRITE_EXTERNAL_STORAGE 권한이 있어야 한다.
 */
fun saveClipToGallery(context: Context, file: File): Uri {
    val resolver = context.contentResolver
    val name = "posebeat_${System.currentTimeMillis()}.mp4"
    val values = ContentValues().apply {
        put(MediaStore.Video.Media.DISPLAY_NAME, name)
        put(MediaStore.Video.Media.MIME_TYPE, MIME)
    }
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
        @Suppress("DEPRECATION")
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), ALBUM)
        val target = file.copyTo(File(dir.apply { mkdirs() }, name))
        @Suppress("DEPRECATION")
        values.put(MediaStore.Video.Media.DATA, target.path)
        return resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("갤러리에 등록하지 못했다")
    }
    values.put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/$ALBUM")
    values.put(MediaStore.Video.Media.IS_PENDING, 1) // 다 쓰기 전에는 다른 앱에 보이지 않게 한다
    val uri = resolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
        ?: error("갤러리에 등록하지 못했다")
    try {
        checkNotNull(resolver.openOutputStream(uri)).use { out -> file.inputStream().use { it.copyTo(out) } }
        resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
    } catch (error: Exception) {
        resolver.delete(uri, null, null)
        throw error
    }
    return uri
}

/** 저장한 클립을 다른 앱(유튜브 쇼츠 등)으로 공유하는 선택 창을 연다. */
fun shareClip(context: Context, uri: Uri) {
    val send = Intent(Intent.ACTION_SEND)
        .setType(MIME)
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, "클립 공유"))
}
