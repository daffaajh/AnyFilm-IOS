package com.anyfilm.app.data

/** One audio track (dub) of a title. Each dub is its own subject on MovieBox. */
data class DubOption(
    val subjectId: String,
    val label: String,
    val original: Boolean = false,
)

/** Subtitle track handed directly to the player (e.g. AniFam play response). */
data class PlaybackSubtitle(
    val label: String,
    val url: String,
)

/** Everything the player needs to (re)resolve a stream, subtitles and audio tracks. */
data class PlaybackRequest(
    val title: String,
    val streamUrl: String,
    val provider: Provider = Provider.Archive,
    val subjectId: String? = null,
    val resourceId: String? = null,
    val se: Int = 1,
    val ep: Int = 1,
    /** Series-only: films must not send se/ep to the BFF. */
    val isSeries: Boolean = false,
    val dubs: List<DubOption> = emptyList(),
    /** Stream sign cookie / Referer bundle used for CDN playback and downloads. */
    val cookie: String = "",
    val posterUrl: String = "",
    /** Sidecar subtitle file in app storage (offline playback). */
    val localSubtitleFile: String = "",
    /** Subtitles already known from the provider (before the player's own scan). */
    val initialSubtitles: List<PlaybackSubtitle> = emptyList(),
    /** Intro range in seconds (AniFam skip data) for the "Lewati intro" action. */
    val introStartSec: Int? = null,
    val introEndSec: Int? = null,
    /** Episode numbers available in the current season (next/prev navigation). */
    val episodeNumbers: List<Int> = emptyList(),
    /** AniFam episode number → episode id, so the player can switch episodes itself. */
    val aniFamEpisodeIds: Map<Int, Int> = emptyMap(),
    val aniFamTrack: String = "sub",
)
