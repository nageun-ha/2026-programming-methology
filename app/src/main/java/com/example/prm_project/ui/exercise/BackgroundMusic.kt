package com.example.prm_project.ui.exercise

import android.media.MediaPlayer
import androidx.annotation.RawRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleStartEffect
import com.example.prm_project.R

/**
 * 운동 배경음악. [playing]이 참인 동안 반복 재생하고, 앱이 백그라운드로 가면 잠시 멈춘다.
 * 화면을 떠나면 플레이어를 해제한다.
 */
@Composable
fun BackgroundMusic(playing: Boolean, @RawRes resId: Int = R.raw.relentless_stride) {
    val context = LocalContext.current
    val player = remember(resId) { MediaPlayer.create(context, resId)?.apply { isLooping = true } }
    DisposableEffect(player) { onDispose { player?.release() } }
    LifecycleStartEffect(player, playing) {
        // 시작 전(prepared) 상태에서 pause()를 부르면 플레이어가 에러 상태가 되므로 재생 중일 때만 멈춘다.
        if (playing) player?.start()
        onStopOrDispose { if (player?.isPlaying == true) player.pause() }
    }
}
