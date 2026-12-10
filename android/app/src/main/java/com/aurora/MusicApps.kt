package com.aurora

/**
 * Las apps de música que Aurora sabe manejar, con su paquete exacto. Se pide SIEMPRE una app concreta:
 * sin paquete Android enseña un selector (YouTube / Spotify / YouTube Music) y «siempre» dejaría una fija.
 * Sin Android para poder probarla en la JVM.
 */
object MusicApps {
    enum class Kind { SPOTIFY, YOUTUBE, YOUTUBE_MUSIC }

    class App(val id: String, val label: String, val pkg: String, val kind: Kind)

    val ALL = listOf(
        App("spotify", "Spotify", "com.spotify.music", Kind.SPOTIFY),
        App("youtube", "YouTube", "com.google.android.youtube", Kind.YOUTUBE),
        App("youtube_music", "YouTube Music", "com.google.android.apps.youtube.music", Kind.YOUTUBE_MUSIC),
    )

    fun byId(id: String): App? = ALL.firstOrNull { it.id == id }
}
