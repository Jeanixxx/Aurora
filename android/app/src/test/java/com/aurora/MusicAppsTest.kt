package com.aurora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MusicAppsTest {
    @Test fun eachIdMapsToItsOwnPackage() {
        assertEquals("com.spotify.music", MusicApps.byId("spotify")!!.pkg)
        assertEquals("com.google.android.youtube", MusicApps.byId("youtube")!!.pkg)
        assertEquals("com.google.android.apps.youtube.music", MusicApps.byId("youtube_music")!!.pkg)
    }

    @Test fun youtubeIsNeverYoutubeMusic() {
        assertEquals(false, MusicApps.byId("youtube")!!.pkg == MusicApps.byId("youtube_music")!!.pkg)
    }

    @Test fun anUnknownIdIsNotGuessed() = assertNull(MusicApps.byId("deezer"))
}
