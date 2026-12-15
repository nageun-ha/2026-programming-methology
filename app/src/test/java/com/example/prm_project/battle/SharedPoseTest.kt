package com.example.prm_project.battle

import com.example.prm_project.model.DetectionState
import com.example.prm_project.model.GuidePoint
import com.example.prm_project.model.Joint
import com.example.prm_project.model.Landmark
import com.example.prm_project.model.PoseFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedPoseTest {
    @Test
    fun `보낸 자세를 받으면 1천분의 1 단위로 같은 관절이 나온다`() {
        val frame = PoseFrame(
            mapOf(Joint.NOSE to Landmark(0.5f, 0.1f, 0.9f), Joint.RIGHT_WRIST to Landmark(0.8234f, 0.3333f, 0.9f)),
            480, 640, 0L, DetectionState.DETECTED,
        )
        val decoded = SharedPose.decode(SharedPose.from(frame).encode())!!
        assertEquals(480, decoded.imageWidth)
        assertEquals(640, decoded.imageHeight)
        assertEquals(setOf(Joint.NOSE, Joint.RIGHT_WRIST), decoded.points.keys)
        assertEquals(GuidePoint(0.823f, 0.333f), decoded.points[Joint.RIGHT_WRIST])
    }

    @Test
    fun `화면 밖 좌표는 가장자리로 자르고 관절이 모두 있어도 보안 규칙의 200자 안에 든다`() {
        val far = SharedPose(4000, 3000, Joint.entries.associateWith { GuidePoint(1.7f, -0.2f) })
        val text = far.encode()
        assertTrue(text.length <= 200)
        assertEquals(GuidePoint(1f, 0f), SharedPose.decode(text)!!.points[Joint.LEFT_ANKLE])
    }

    @Test
    fun `관절이 없는 자세도 보내고 받을 수 있다`() {
        val empty = SharedPose(3, 4, emptyMap())
        assertEquals(empty, SharedPose.decode(empty.encode()))
    }

    @Test
    fun `같은 자세도 번호가 다르면 다른 값으로 보내고 받으면 같은 자세다`() {
        val pose = SharedPose(480, 640, mapOf(Joint.NOSE to GuidePoint(0.5f, 0.1f)))
        val first = pose.encode(1)
        val second = pose.encode(2)
        assertTrue(first != second)
        assertEquals(SharedPose.decode(first), SharedPose.decode(second))
        assertTrue(pose.encode(99).length <= 200)
    }

    @Test
    fun `형식이 맞지 않으면 무시한다`() {
        assertNull(SharedPose.decode(SharedPose.NOT_SHARED))
        assertNull(SharedPose.decode("480,640,1;1,2"))
        assertNull(SharedPose.decode("480,640" + ";".repeat(Joint.entries.size)))
        assertNull(SharedPose.decode("0,640,1" + ";".repeat(Joint.entries.size)))
        assertNull(SharedPose.decode("480,640,1;a,b" + ";".repeat(Joint.entries.size - 1)))
    }
}
