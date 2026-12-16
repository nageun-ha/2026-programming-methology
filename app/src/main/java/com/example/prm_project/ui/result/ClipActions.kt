package com.example.prm_project.ui.result

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.prm_project.clip.ClipStatus
import com.example.prm_project.clip.LatestClip
import com.example.prm_project.clip.saveClipToGallery
import com.example.prm_project.clip.shareClip
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 결과 화면의 클립 버튼. 방금 운동의 클립이 있으면 "클립 저장"으로 갤러리에 저장하고, 저장한 뒤에는 "클립 공유"가 된다.
 * 녹화에 실패했다면 안내 문구를 표시한다.
 */
@Composable
fun ClipActions() {
    val status by LatestClip.status.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var saved by rememberSaveable(status) { mutableStateOf<Uri?>(null) }
    var saving by remember { mutableStateOf(false) }
    val save = { file: File ->
        saving = true
        scope.launch(Dispatchers.Main.immediate) {
            runCatching { withContext(Dispatchers.IO) { saveClipToGallery(context, file) } }
                .onSuccess {
                    saved = it
                    Toast.makeText(context, "갤러리에 클립을 저장했어요", Toast.LENGTH_SHORT).show()
                }
                .onFailure {
                    Log.e("ClipActions", "saving clip failed", it)
                    Toast.makeText(context, "클립을 저장하지 못했어요", Toast.LENGTH_SHORT).show()
                }
            saving = false
        }
    }
    // Android 9 이하만 공용 Movies 폴더에 쓰는 권한이 필요하다
    val permission = rememberLauncherForActivityResult(RequestPermission()) { ok ->
        val ready = LatestClip.status.value as? ClipStatus.Ready
        if (ok && ready != null) save(ready.file)
        else if (!ok) Toast.makeText(context, "저장 권한이 있어야 클립을 저장할 수 있어요", Toast.LENGTH_SHORT).show()
    }
    when (val clip = status) {
        ClipStatus.None -> Unit
        ClipStatus.Failed -> Text("운동 클립을 녹화하지 못했어요")
        ClipStatus.Finishing -> TextButton(onClick = {}, enabled = false) { Text("클립 준비 중…") }
        is ClipStatus.Ready -> saved?.let { uri ->
            TextButton(onClick = { shareClip(context, uri) }) { Text("클립 공유") }
        } ?: TextButton(
            onClick = {
                val needsPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
                    PackageManager.PERMISSION_GRANTED
                if (needsPermission) permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) else save(clip.file)
            },
            enabled = !saving,
        ) { Text(if (saving) "저장 중…" else "클립 저장") }
    }
}
