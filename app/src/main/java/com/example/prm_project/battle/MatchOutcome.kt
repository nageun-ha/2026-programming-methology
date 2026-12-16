package com.example.prm_project.battle

/** 대결 결과. [VOID]는 경기 무효다. */
enum class MatchOutcome { WIN, LOSE, DRAW, VOID }

/**
 * 서버에서 `status=finished`가 확인된 뒤의 두 참가자 데이터로 승패를 정한다. 두 폰이 같은 함수를 쓴다.
 *
 * 1. 둘 다 끝까지 했으면 점수로 비교하고, 같으면 무승부
 * 2. 한 명만 끝까지 했으면 그 사람 승리
 * 3. 둘 다 못 끝냈으면 한 명만 연결이 끊긴 경우 그 사람 패배, 아니면 경기 무효
 */
fun decideOutcome(me: PlayerSnapshot, opponent: PlayerSnapshot): MatchOutcome = when {
    me.finished && opponent.finished -> when {
        me.score > opponent.score -> MatchOutcome.WIN
        me.score < opponent.score -> MatchOutcome.LOSE
        else -> MatchOutcome.DRAW
    }
    me.finished -> MatchOutcome.WIN
    opponent.finished -> MatchOutcome.LOSE
    !me.connected && opponent.connected -> MatchOutcome.LOSE
    me.connected && !opponent.connected -> MatchOutcome.WIN
    else -> MatchOutcome.VOID
}
