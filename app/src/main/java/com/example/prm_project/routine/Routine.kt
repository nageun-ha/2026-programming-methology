package com.example.prm_project.routine

import com.example.prm_project.judge.allChartOptions
import com.example.prm_project.judge.chartOption
import kotlin.random.Random

/**
 * 채보를 내 순서대로 이어 하는 운동 루틴. 예: 기본 → 하체 집중 → 기본 → 빠른 템포.
 *
 * @property chartIds 할 채보 id 순서. 같은 채보를 여러 번 넣을 수 있다.
 * @property shareCode 한 번 공유했으면 그 코드. 다시 공유할 때 새로 올리지 않고 같은 코드를 쓴다.
 */
data class Routine(
    val id: String,
    val name: String,
    val chartIds: List<String>,
    val shareCode: String? = null,
) {
    /** "기본 → 하체 집중 → 기본". */
    val summary: String get() = chartIds.joinToString(" → ") { chartOption(it).title }

    companion object {
        const val NAME_MAX = 20
        const val MAX_STEPS = 10

        /** 공유한 루틴 안의 내 채보는 채보 공유 코드로 적는다: "code:ABC234". */
        const val CODE_PREFIX = "code:"

        /** 이름의 앞뒤 공백과 줄바꿈·탭을 없애고 길이를 자른다. 저장 형식이 줄과 탭으로 나뉘기 때문이다. */
        fun cleanName(name: String): String =
            name.replace(Regex("[\\t\\r\\n]"), " ").trim().take(NAME_MAX)

        /** 쉼표로 이은 채보 id를 읽는다. 모르는 id(이 기기에 없는 내 채보 포함)는 버리고 [MAX_STEPS]개까지만 쓴다. */
        // 추후 개선: 현재 없어진 채보(삭제했거나 decode 에서 빠진 내 채보)는 여기서 말없이 빠지고, 남는 채보가 없으면 루틴 전체가 버려진다.
        //   계획: 내 채보를 지울 때 그 채보를 쓰는 루틴 수를 확인창에 보여 주고 루틴에서도 함께 뺀다(UserChartViewModel.delete).
        fun parseCharts(text: String): List<String> =
            text.split(',').filter { id -> allChartOptions().any { it.id == id } }.take(MAX_STEPS)

        /** 받은 루틴의 채보 목록. [parseCharts]에 더해 내 채보 자리인 "code:코드" 항목도 남긴다. */
        fun parseSharedCharts(text: String): List<String> =
            text.split(',').filter { id ->
                allChartOptions().any { it.id == id } || (id.startsWith(CODE_PREFIX) && RoutineCodes.isValid(id.removePrefix(CODE_PREFIX)))
            }.take(MAX_STEPS)
    }
}

/** 루틴 목록을 한 줄에 루틴 하나씩 "id 탭 이름 탭 채보들 탭 공유코드"로 적는다. */
fun encodeRoutines(routines: List<Routine>): String =
    routines.joinToString("\n") { listOf(it.id, Routine.cleanName(it.name), it.chartIds.joinToString(","), it.shareCode.orEmpty()).joinToString("\t") }

/** [encodeRoutines]의 반대. 깨진 줄과 채보가 하나도 없는 루틴은 버린다. */
fun decodeRoutines(text: String?): List<Routine> =
    text.orEmpty().lines().mapNotNull { line ->
        val parts = line.split('\t')
        if (parts.size < 3 || parts[0].isBlank()) return@mapNotNull null
        val charts = Routine.parseCharts(parts[2]).ifEmpty { return@mapNotNull null }
        Routine(parts[0], parts[1].ifBlank { "내 루틴" }, charts, parts.getOrNull(3)?.takeIf { RoutineCodes.isValid(it) })
    }

/** 루틴 공유 코드. 헷갈리기 쉬운 0·O·1·I·L은 쓰지 않는 대문자·숫자 6자다. */
object RoutineCodes {
    const val LENGTH = 6
    private const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"

    fun new(random: Random = Random.Default): String = String(CharArray(LENGTH) { ALPHABET[random.nextInt(ALPHABET.length)] })

    /** 입력한 코드를 대문자로 바꾸고 공백·하이픈을 없앤다. */
    fun normalize(input: String): String = input.uppercase().filter { it != ' ' && it != '-' }

    fun isValid(code: String): Boolean = code.length == LENGTH && code.all { it in ALPHABET }
}
