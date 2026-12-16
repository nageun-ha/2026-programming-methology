package com.example.prm_project.data

import android.content.Context
import android.content.SharedPreferences
import com.example.prm_project.chartgen.UserChart
import com.example.prm_project.chartgen.UserChartCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 영상으로 만든 내 채보 목록을 앱 전용 환경설정 파일에 JSON으로 저장한다. */
class UserChartStore internal constructor(private val preferences: SharedPreferences) {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences("user_charts", Context.MODE_PRIVATE),
    )

    fun load(): List<UserChart> = UserChartCodec.decodeAll(preferences.getString(KEY, null))

    /** 목록 전체를 디스크에 저장한다. 저장에 실패하면 예외를 던진다. */
    suspend fun save(charts: List<UserChart>): Unit = withContext(Dispatchers.IO) {
        check(preferences.edit().putString(KEY, UserChartCodec.encodeAll(charts)).commit()) { "Could not persist user charts" }
    }

    private companion object {
        const val KEY = "charts"
    }
}
