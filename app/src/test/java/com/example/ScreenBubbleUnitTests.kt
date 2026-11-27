package com.example

import com.example.data.ChatSender
import com.example.data.ChatStateHolder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ScreenBubbleUnitTests {

    @Test
    fun `chat state holder tracks messages and vision cursor indicators`() {
        ChatStateHolder.clearMessages()
        ChatStateHolder.setScreenVisionActive(true)
        ChatStateHolder.setCursorActive(true)

        ChatStateHolder.addMessage(ChatSender.USER, "Scroll TikTok ke bawah")
        ChatStateHolder.addMessage(
            sender = ChatSender.AI,
            text = "Siap, menggeser layar TikTok ke video berikutnya.",
            actionBadge = "SWIPE UP",
        )

        assertTrue(ChatStateHolder.isScreenVisionActive.value)
        assertTrue(ChatStateHolder.isCursorActive.value)
        assertEquals(2, ChatStateHolder.messages.value.size)
        assertEquals("SWIPE UP", ChatStateHolder.messages.value.last().actionBadge)

        ChatStateHolder.setScreenVisionActive(false)
        ChatStateHolder.setCursorActive(false)
        ChatStateHolder.clearMessages()
    }
}
