package com.example.prm_project.battle

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomNamesTest {
    @Test
    fun `방 이름은 한글·영문·숫자 2~12자만 된다`() {
        assertTrue(RoomNames.isValidName("우리반"))
        assertTrue(RoomNames.isValidName("Ab"))
        assertTrue(RoomNames.isValidName("가나다라마바사아자차카타"))
        assertFalse(RoomNames.isValidName("가"))
        assertFalse(RoomNames.isValidName("가나다라마바사아자차카타파"))
        assertFalse(RoomNames.isValidName("우리 반"))
        assertFalse(RoomNames.isValidName("ㅋㅋ"))
        assertFalse(RoomNames.isValidName("room/1"))
        assertFalse(RoomNames.isValidName("a.b"))
    }

    @Test
    fun `비밀번호는 숫자 4자리만 된다`() {
        assertTrue(RoomNames.isValidPassword("0123"))
        assertFalse(RoomNames.isValidPassword("123"))
        assertFalse(RoomNames.isValidPassword("12345"))
        assertFalse(RoomNames.isValidPassword("12a4"))
    }

    @Test
    fun `방 키는 UTF-8 16진수이고 보안 규칙의 길이 4~72자 안에 든다`() {
        assertEquals("4162", RoomNames.roomKey("Ab"))
        assertEquals("ec9ab0eba6acebb098", RoomNames.roomKey("우리반"))
        val longest = RoomNames.roomKey("가나다라마바사아자차카타")
        assertEquals(72, longest.length)
        assertTrue(longest.matches(Regex("^[0-9a-f]+$")))
    }

    @Test
    fun `비밀번호 해시는 64자 16진수이고 방마다 다르다`() {
        val hash = RoomNames.passwordHash(RoomNames.roomKey("우리반"), "1234")
        assertEquals(64, hash.length)
        assertTrue(hash.matches(Regex("^[0-9a-f]+$")))
        assertEquals(hash, RoomNames.passwordHash(RoomNames.roomKey("우리반"), "1234"))
        assertTrue(hash != RoomNames.passwordHash(RoomNames.roomKey("너네반"), "1234"))
        assertTrue(hash != RoomNames.passwordHash(RoomNames.roomKey("우리반"), "1235"))
    }

    @Test
    fun `입장 전 확인은 없는 방, 내 방, 꽉 찬 방, 시작한 방, 방장이 나간 방 순서로 걸러 낸다`() {
        val host = PlayerSnapshot(connected = true)
        val waiting = RoomSnapshot("h", null, RoomStatus.WAITING, mapOf("h" to host))
        assertEquals(LobbyError.NOT_FOUND, RoomNames.joinError(null, "g"))
        assertEquals(LobbyError.OWN_ROOM, RoomNames.joinError(waiting, "h"))
        assertEquals(LobbyError.FULL, RoomNames.joinError(waiting.copy(guestUid = "x"), "g"))
        assertEquals(LobbyError.ALREADY_STARTED, RoomNames.joinError(waiting.copy(status = RoomStatus.FINISHED), "g"))
        assertEquals(LobbyError.HOST_GONE, RoomNames.joinError(waiting.copy(players = mapOf("h" to PlayerSnapshot())), "g"))
        assertNull(RoomNames.joinError(waiting, "g"))
    }
}
