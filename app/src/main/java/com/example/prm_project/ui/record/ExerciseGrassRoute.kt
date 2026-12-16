package com.example.prm_project.ui.record

import android.util.Log
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import com.example.prm_project.data.monthlyBars
import com.example.prm_project.model.ExerciseRecord
import java.time.LocalDate
import java.time.YearMonth
import kotlin.coroutines.cancellation.CancellationException

/** 완료 기록을 한 번 조회해 최근 60일의 잔디와 이번 달 막대를 표시한다. */
@Composable
fun ExerciseGrassRoute(
    repository: RecordRepository,
    modifier: Modifier = Modifier,
    today: LocalDate = LocalDate.now(),
) {
    val from = today.minusDays(59)
    val month = YearMonth.from(today)
    var attempt by rememberSaveable { mutableIntStateOf(0) }
    val state = produceState<Result<List<ExerciseRecord>>?>(null, repository, today, attempt) {
        value = null
        value = try {
            Result.success(repository.recordsBetween(from, today))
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
        else -> {
            val records = state.getOrThrow()
            Column(modifier.verticalScroll(rememberScrollState())) {
                ExerciseGrassScreen(from, today, dailyLevels(records, from, today))
                MonthlyBarsScreen(month, monthlyBars(records, month))
                SavedClipsSection()
            }
        }
    }
}
