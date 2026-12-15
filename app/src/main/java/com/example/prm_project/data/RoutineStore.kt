package com.example.prm_project.data

import android.content.Context
import android.content.SharedPreferences
import com.example.prm_project.routine.Routine
import com.example.prm_project.routine.decodeRoutines
import com.example.prm_project.routine.encodeRoutines
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 내 루틴 목록을 앱 전용 환경설정 파일에 저장한다. */
class RoutineStore internal constructor(private val preferences: SharedPreferences) {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences("routines", Context.MODE_PRIVATE),
    )

    fun load(): List<Routine> = decodeRoutines(preferences.getString(KEY, null))

    /** 목록 전체를 디스크에 저장한 뒤 반환한다. 저장에 실패하면 예외를 던진다. */
    suspend fun save(routines: List<Routine>): Unit = withContext(Dispatchers.IO) {
        check(preferences.edit().putString(KEY, encodeRoutines(routines)).commit()) { "Could not persist routines" }
    }

    private companion object {
        const val KEY = "routines"
    }
}
