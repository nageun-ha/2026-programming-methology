package com.example.prm_project.battle

import com.example.prm_project.model.CalibrationConfig
import com.example.prm_project.model.Grade

/** 1:1 대결 규칙에서 정한 값. 규칙을 바꿀 때는 여기만 고친다. */
object BattleRules {
    /** 등급별 점수. 인식 실패는 등급과 관계없이 [RECOGNITION_FAILED_POINTS]다. */
    fun points(grade: Grade): Int = when (grade) {
        Grade.PERFECT -> 3
        Grade.GREAT -> 2
        Grade.BAD -> 1
        Grade.MISS -> 0
    }

    /** 인식 실패(`recognitionFailed`) 판정의 점수. 콤보도 초기화한다. */
    const val RECOGNITION_FAILED_POINTS = 0

    /** 콤보를 1 올리는 등급. 다른 등급과 인식 실패는 콤보를 0으로 만든다. */
    fun continuesCombo(grade: Grade): Boolean = grade == Grade.PERFECT || grade == Grade.GREAT

    /** 콤보가 이 값 이상이 된 성공 판정마다 [COMBO_BONUS_POINTS]를 더한다. 5번째 성공부터다. */
    const val COMBO_BONUS_FROM = 5
    const val COMBO_BONUS_POINTS = 1

    /** 상대가 끝나지 않았는데 상대의 박자 번호가 이만큼 그대로면 상대 기권패로 처리한다. */
    const val OPPONENT_STALL_MS = 5_000L

    /** 내 운동이 끝난 뒤 이만큼 서버에 다시 연결되지 않으면 결과를 확인할 수 없음으로 끝낸다. */
    const val RESULT_WAIT_MS = 10_000L

    /** 대결에서 쓰는 보정값. 허용 오차 보정은 0으로 고정하고 지연 보정은 그대로 쓴다. */
    fun calibration(local: CalibrationConfig): CalibrationConfig = local.copy(toleranceOffsetDeg = 0f)
}
