package com.aurora

import org.junit.Assert.assertEquals
import org.junit.Test

class ConversationTest {
    @Test fun newMessagesAreStillFoundAfterTheHistoryIsFull() {
        repeat(250) { Conversation.add(Conversation.Msg(false, "viejo $it")) }   // pasa del tope de 200
        val painted = Conversation.total()
        Conversation.add(Conversation.Msg(false, "desde el coche"))
        assertEquals(listOf("desde el coche"), Conversation.since(painted).map { it.text })
        assertEquals(200, Conversation.since(0).size)
    }
}
