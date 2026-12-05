package com.example.prm_project.ui.record

import android.util.Log
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.prm_project.data.RecordRepository
import com.example.prm_project.data.dailyLevels
import java.time.LocalDate
import kotlin.coroutines.cancellation.CancellationException

/** 저장된 완료 기록을 조회해 데모 범위인 최근 60일의 잔디를 표시한다. */
@Composable
fun ExerciseGrassRoute(
    repository: RecordRepository,
    modifier: Modifier = Modifier,
    today: LocalDate = LocalDate.now(),
) {
    val from = today.minusDays(59)
    var attempt by rememberSaveable { mutableIntStateOf(0) }
    val state = produceState<Result<Map<LocalDate, Int>>?>(null, repository, today, attempt) {
        value = null
        value = try {
            Result.success(dailyLevels(repository.recordsBetween(from, today), from, today))
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.e("ExerciseGrassRoute", "운동 기록 조회 실패", error)
            Result.failure(error)
        }
    }.value
    when {
        state == null -> Text("운동 기록을 불러오는 중", modifier.padding(24.dp))
        state.isFailure -> Column(modifier.padding(24.dp)) {
            Text("운동 기록을 불러오지 못했어요")
            TextButton(onClick = { attempt++ }) { Text("다시 시도") }
        }
        else -> ExerciseGrassScreen(from, today, state.getOrThrow(), modifier)
    }
}
