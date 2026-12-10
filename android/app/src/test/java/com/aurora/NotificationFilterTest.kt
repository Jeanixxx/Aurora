package com.aurora

import org.junit.Assert.assertEquals
import org.junit.Test

class NotificationFilterTest {
    private fun keep(cat: String?, text: Boolean = true, ongoing: Boolean = false, summary: Boolean = false) =
        NotificationFilter.keep(cat, ongoing, summary, text)

    @Test fun messagesAreKept() = assertEquals(true, keep("msg"))
    @Test fun nowPlayingMusicIsDropped() = assertEquals(false, keep("transport"))
    @Test fun downloadsAndServicesAreDropped() { assertEquals(false, keep("progress")); assertEquals(false, keep("service")) }
    @Test fun ongoingAndGroupSummariesAreDropped() { assertEquals(false, keep("msg", ongoing = true)); assertEquals(false, keep("msg", summary = true)) }
    @Test fun hiddenTextFromANonMessagingAppIsDropped() = assertEquals(false, keep(null, text = false))
    @Test fun hiddenTextFromAMessagingAppIsKept() = assertEquals(true, keep("msg", text = false))
    @Test fun anAppWithoutCategoryButWithTextIsKept() = assertEquals(true, keep(null))
}
