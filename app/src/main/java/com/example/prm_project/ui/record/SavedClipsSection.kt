package com.example.prm_project.ui.record

import android.graphics.Bitmap
import android.os.Build
import android.util.Log
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.example.prm_project.clip.SavedClip
import com.example.prm_project.clip.playClip
import com.example.prm_project.clip.savedClips
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 갤러리에 저장한 운동 클립을 최근 것부터 가로로 보여 준다. 누르면 동영상 앱으로 재생한다.
 * 화면에 돌아올 때마다(갤러리에서 지우고 왔을 때 등) 다시 읽는다.
 */
@Composable
fun SavedClipsSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var reload by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        reload++
        onPauseOrDispose {}
    }
    val clips by produceState<List<SavedClip>?>(null, reload) {
        value = withContext(Dispatchers.IO) {
            runCatching { savedClips(context) }.onFailure { Log.e("SavedClipsSection", "클립 조회 실패", it) }.getOrNull()
        } ?: value.orEmpty()
    }
    Column(modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("저장한 클립", style = MaterialTheme.typography.titleMedium)
        val list = clips
        when {
            list == null -> Text("클립을 불러오는 중")
            list.isEmpty() -> Text("운동 결과 화면에서 클립을 저장하면 여기에 모여요", color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                list.forEach { clip -> ClipCard(clip) { playClip(context, clip.uri) } }
            }
        }
    }
}

@Composable
private fun ClipCard(clip: SavedClip, onClick: () -> Unit) {
    val context = LocalContext.current
    val thumbnail by produceState<Bitmap?>(null, clip.uri) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) value = withContext(Dispatchers.IO) {
            runCatching { context.contentResolver.loadThumbnail(clip.uri, Size(270, 480), null) }.getOrNull()
        }
    }
    Column(Modifier.clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            Modifier.size(108.dp, 192.dp).clip(RoundedCornerShape(12.dp)).background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            thumbnail?.let { Image(it.asImageBitmap(), "운동 클립", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            Text("▶", color = Color.White, style = MaterialTheme.typography.headlineMedium)
        }
        val date = Instant.ofEpochSecond(clip.dateAddedSec).atZone(ZoneId.systemDefault())
        Text(DATE.format(date), style = MaterialTheme.typography.labelMedium)
        Text("%d:%02d".format(clip.durationMs / 60_000, clip.durationMs / 1000 % 60), style = MaterialTheme.typography.labelSmall)
    }
}

private val DATE = DateTimeFormatter.ofPattern("M월 d일 HH:mm")
