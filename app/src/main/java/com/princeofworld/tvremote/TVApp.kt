package com.princeofworld.tvremote

/** TV app destinations sent only to the selected TV's network driver. */
enum class TVApp(val label: String, val androidDialName: String, val samsungAppId: String?, val lgAppId: String?) {
    YOUTUBE("YouTube", "YouTube", "111299001912", "youtube.leanback.v4"),
    NETFLIX("Netflix", "Netflix", "3201907018807", "netflix"),
    PLAY_STORE("Play Store", "PlayStore", null, null),
    CHROME("Chrome", "Chrome", null, null),
    INSTAGRAM("Instagram", "Instagram", null, null)
}
