package com.example.prm_project.battle

import com.example.prm_project.model.JudgeResult

/**
 * 대결 점수와 대결용 콤보.
 *
 * [com.example.prm_project.model.ExerciseState.combo]는 인식 실패를 성공으로 세므로 쓰지 않고 따로 센다.
 * 같은 `beatIndex`의 판정은 처음 한 번만 센다.
 */
class BattleScore {
    var score = 0
        private set
    var combo = 0
        private set
    var recognitionFailCount = 0
        private set

    private val countedBeats = HashSet<Int>()

    /** 지금까지 센 판정 수. */
    val judgedCount: Int get() = countedBeats.size

    /** 판정 하나를 반영한다. 이미 센 박자면 무시하고 false를 돌려준다. */
    fun apply(result: JudgeResult): Boolean {
        if (!countedBeats.add(result.beatIndex)) return false
        when {
            result.recognitionFailed -> {
                recognitionFailCount++
                combo = 0
                score += BattleRules.RECOGNITION_FAILED_POINTS
            }
            BattleRules.continuesCombo(result.grade) -> {
                combo++
                score += BattleRules.points(result.grade)
                if (combo >= BattleRules.COMBO_BONUS_FROM) score += BattleRules.COMBO_BONUS_POINTS
            }
            else -> {
                combo = 0
                score += BattleRules.points(result.grade)
            }
        }
        return true
    }
}
