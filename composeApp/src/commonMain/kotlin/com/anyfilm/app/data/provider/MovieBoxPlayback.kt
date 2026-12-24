package com.anyfilm.app.data.provider

import kotlinx.coroutines.CancellationException

private const val MAX_SUBTITLE_STREAM_IDS = 4

/** Ordered player candidates plus the stream ids that may carry captions. */
data class MovieBoxPlayback(
    val streams: List<PlayStream>,
    val subtitleStreamIds: List<String> = emptyList(),
    val mobilePlayInfoRaw: String = "",
)

/**
 * Best-first order for AVPlayer:
 * H.264 (TV BFF → mobile BFF → web contract) before HEVC/DASH leftovers, with
 * `/resource/v2` mirrors only as a last resort. Adaptive HLS entries stay whole.
 */
fun orderPlaybackCandidates(
    mobile: List<PlayStream>,
    web: List<PlayStream>,
    tv: List<PlayStream>,
    mirrors: List<PlayStream>,
): List<PlayStream> {
    fun List<PlayStream>.codec(h264: Boolean): List<PlayStream> =
        filter { it.isPlayable() && it.isH264 == h264 }.sortedByDescending { it.resolution }

    return (
        tv.codec(h264 = true) +
            mobile.codec(h264 = true) +
            web.filter { it.isPlayable() } +
            tv.codec(h264 = false) +
            mobile.codec(h264 = false) +
            mirrors.filter { it.isPlayable() }
        ).distinctBy { it.url }
}

/**
 * Collects ids accepted by `get-stream-captions`: the mobile play-info streamId
 * (present even when that stream is DASH) first, then TV resourceIds. The TV ids
 * cover titles where the mobile play-info omitted its stream id.
 */
fun collectSubtitleStreamIds(mobileRaw: String, tvRaw: String): List<String> {
    val info = parsePlayInfo(mobileRaw)
    val mobileIds = info?.let { data ->
        (data.streams + data.streamList).mapNotNull { stream ->
            stream.streamKey.trim().takeIf { it.isNotEmpty() }
        }
    }.orEmpty()
    val tvIds = parseTvPlayStreams(tvRaw).mapNotNull { stream ->
        stream.streamKey.trim().takeIf { it.isNotEmpty() }
    }
    return (mobileIds + tvIds).distinct().take(MAX_SUBTITLE_STREAM_IDS)
}

/**
 * Resolves one MovieBox play session across the mobile BFF, the TV BFF and the
 * public web contract, falling back to `/resource/v2` mirrors last. Keeps the
 * mobile play-info raw payload for inline subtitles.
 */
suspend fun resolveMovieBoxPlayback(
    client: MovieBoxClient,
    subjectId: String,
    resourceId: String?,
    title: String,
    se: Int = 0,
    ep: Int = 0,
    detailUrl: String? = null,
    webClient: MovieBoxWebClient = SharedMovieBoxWebClient,
): MovieBoxPlayback {
    val rid = resourceId ?: attempt { client.detailExtras(subjectId).resourceId }
        ?: return MovieBoxPlayback(emptyList())
    val mobileRaw = client.playInfo(subjectId, rid, se = se, ep = ep)
    val info = parsePlayInfo(mobileRaw)
    val mobile = (info?.let { data -> data.streams.ifEmpty { data.streamList } } ?: emptyList()).playableStreams()

    // The TV BFF returns full progressive H.264 resources while mobile often has DASH only.
    val tvRaw = attempt { client.tvPlayInfo(subjectId, se = se, ep = ep) }.orEmpty()
    val tv = parseTvPlayStreams(tvRaw).playableStreams()

    // Only ask the (slow, rate-limited) web contract when no H.264 is available yet.
    val web = if (mobile.none { it.isH264 } && tv.none { it.isH264 }) {
        attempt { webClient.resolvePlay(subjectId, title, detailUrl, se = se, ep = ep) }
    } else {
        null
    }
    val webStreams = web?.streams?.map { stream ->
        PlayStream(
            format = "MP4",
            url = stream.url,
            resolutions = stream.resolution.toString(),
            size = stream.size,
            id = stream.id,
            codecName = stream.codecName,
            signCookie = MovieBoxWebClient.WEB_MEDIA_COOKIE,
        )
    }.orEmpty()

    val mirrors = if (mobile.isEmpty() && tv.isEmpty() && webStreams.isEmpty()) {
        attempt { client.resourceMirrors(subjectId, se = se, ep = ep) }
            .orEmpty()
            .map { it.toPlayStream() }
            .playableStreams()
    } else {
        emptyList()
    }

    val ordered = orderPlaybackCandidates(mobile = mobile, web = webStreams, tv = tv, mirrors = mirrors)
    return MovieBoxPlayback(
        streams = ordered,
        subtitleStreamIds = collectSubtitleStreamIds(mobileRaw, tvRaw),
        mobilePlayInfoRaw = mobileRaw,
    )
}

private suspend fun <T> attempt(block: suspend () -> T): T? =
    try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
