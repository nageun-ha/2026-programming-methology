package com.example.prm_project.routine

import com.example.prm_project.chartgen.UserChart

/** 루틴 공유·가져오기에서 사용자에게 보여 줄 오류. */
enum class ShareError(val message: String) {
    INVALID_CODE("코드는 영문·숫자 6자예요."),
    NOT_FOUND("없는 코드예요. 코드를 확인해 주세요."),
    NETWORK("인터넷 연결을 확인해 주세요."),
    UNKNOWN("잠시 후 다시 시도해 주세요."),
}

sealed interface ShareResult<out T> {
    data class Done<T>(val value: T) : ShareResult<T>
    data class Failed(val error: ShareError) : ShareResult<Nothing>
}

/** 루틴을 코드로 올리고 코드로 받는다. 화면은 이 인터페이스만 보고 Firebase를 직접 참조하지 않는다. */
interface RoutineShare {
    /** 루틴의 이름과 채보 순서를 올리고 공유 코드를 돌려준다. */
    suspend fun upload(routine: Routine): ShareResult<String>

    /** 코드의 루틴을 받는다. 받은 루틴의 id는 비어 있으니 저장할 때 새로 정한다. */
    suspend fun download(code: String): ShareResult<Routine>
}

/** 내 채보를 코드로 올리고 받는다. 루틴 안의 내 채보도 이것으로 먼저 올린다. */
interface ChartShare {
    /** 채보(자세 각도·뼈 방향·박자·이름)를 올리고 공유 코드를 돌려준다. */
    suspend fun upload(chart: UserChart): ShareResult<String>

    /** 코드의 채보를 받는다. 이 기기에서 쓸 새 id가 붙어 있다. */
    suspend fun download(code: String): ShareResult<UserChart>
}
