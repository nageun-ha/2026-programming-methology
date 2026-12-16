package com.example.prm_project.battle

import com.example.prm_project.judge.ChartPick
import java.security.MessageDigest

/** 방 만들기·입장에서 사용자에게 보여 줄 오류. */
enum class LobbyError(val message: String) {
    INVALID_NAME("방 이름은 한글·영문·숫자 2~12자로 정해 주세요."),
    INVALID_PASSWORD("비밀번호는 숫자 4자리로 정해 주세요."),
    NAME_TAKEN("이미 있는 방 이름이에요. 다른 이름을 써 주세요."),
    NOT_FOUND("없는 방이에요. 방 이름을 확인해 주세요."),
    FULL("이미 다른 사람이 들어간 방이에요."),
    ALREADY_STARTED("이미 시작한 방이에요."),
    HOST_GONE("방장이 나간 방이에요."),
    OWN_ROOM("내가 만든 방에는 들어갈 수 없어요."),
    WRONG_PASSWORD("비밀번호가 틀렸어요."),
    ROOM_CLOSED("방이 닫혔어요. 대기 방은 10분이 지나면 닫힐 수 있어요."),
    NETWORK("인터넷 연결을 확인해 주세요."),
    SIGN_IN_FAILED("로그인하지 못했어요. 잠시 후 다시 시도해 주세요."),
    UNKNOWN("방에 연결하지 못했어요. 잠시 후 다시 시도해 주세요."),
}

/** 방 만들기·입장 결과. 성공하면 방 리스너가 붙은 연결을 돌려준다. */
sealed interface LobbyResult {
    data class Joined(val connection: MatchConnection) : LobbyResult
    data class Failed(val error: LobbyError) : LobbyResult
}

/** 이름과 비밀번호로 방을 만들고 들어간다. 화면은 이 인터페이스만 보고 Firebase를 직접 참조하지 않는다. */
interface MatchLobby {
    /**
     * [chart] 채보로 방을 만든다. 방장은 손님을 기다리는 동안 [MatchConnection.room]으로 입장을 본다.
     * 채보를 저장하지 못하면 기본 채보 방이 된다. 실제로 쓰는 채보는 [RoomSnapshot.chart]에 있다.
     */
    suspend fun createRoom(name: String, password: String, chart: ChartPick): LobbyResult

    /** 방에 들어간다. 없는 방, 꽉 찬 방, 시작한 방, 방장이 나간 방은 쓰기 전에 걸러 낸다. */
    suspend fun joinRoom(name: String, password: String): LobbyResult
}

/** 방 이름·비밀번호 규칙과 방 키·해시 계산. 보안 규칙의 방 키 조건(16진수 4~72자)과 맞춘다. */
object RoomNames {
    const val NAME_MIN = 2
    const val NAME_MAX = 12
    const val PASSWORD_LENGTH = 4

    fun isValidName(name: String): Boolean =
        name.length in NAME_MIN..NAME_MAX && name.all { it in '가'..'힣' || it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' }

    fun isValidPassword(password: String): Boolean =
        password.length == PASSWORD_LENGTH && password.all { it in '0'..'9' }

    /** 방 이름의 UTF-8 바이트를 16진수로 쓴 방 키. 한글도 규칙의 정규식으로 검사할 수 있다. */
    fun roomKey(name: String): String = name.toByteArray(Charsets.UTF_8).toHex()

    /** 비밀번호 원문 대신 저장하고 비교하는 SHA-256 해시(16진수 64자). */
    // 추후 개선: 현재 비밀번호가 숫자 4자리(1만 가지)이고 입장 시도 횟수 제한이 없어, 앱을 거치지 않으면 대입으로 빈 방의 손님 자리를 먼저 차지할 수 있다(이미 찬 방은 규칙이 막는다).
    //   계획: roomSecrets/{방}/tries/{uid} 횟수를 입장 요청과 함께 +1 하게 하고 규칙으로 5회까지만 허용한다.
    fun passwordHash(roomKey: String, password: String): String =
        MessageDigest.getInstance("SHA-256").digest("$roomKey:$password".toByteArray(Charsets.UTF_8)).toHex()

    /** 입장 전에 읽은 방으로 걸러 낼 오류. 문제가 없으면 null이고, 그래도 거부되면 비밀번호가 틀린 것이다. */
    fun joinError(room: RoomSnapshot?, myUid: String): LobbyError? = when {
        room == null -> LobbyError.NOT_FOUND
        room.hostUid == myUid -> LobbyError.OWN_ROOM
        room.guestUid != null -> LobbyError.FULL
        room.status != RoomStatus.WAITING -> LobbyError.ALREADY_STARTED
        room.players[room.hostUid]?.connected != true -> LobbyError.HOST_GONE
        else -> null
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}
