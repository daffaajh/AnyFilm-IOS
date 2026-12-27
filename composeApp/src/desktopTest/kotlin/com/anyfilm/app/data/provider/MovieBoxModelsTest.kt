package com.anyfilm.app.data.provider

import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MovieBoxModelsTest {
    @Test
    fun parsesDubsResourcesAndCaptionsFromDetail() {
        val raw = """
            {"code":0,"data":{
              "subjectId":"111",
              "title":"Spider-Man",
              "description":"A movie",
              "seNum":12,
              "dubs":[
                {"subjectId":"111","lanName":"English","original":true},
                {"subjectId":"222","lanName":"Hindi","original":false}
              ],
              "resourceDetectors":[
                {"resourceId":"987654","name":"Server 1","totalEpisode":12},
                {"resourceId":"-5","name":"Mirror"}
              ],
              "subTitleList":[
                {"lan":"en","lanName":"English","url":"https://cdn.example/en.srt"}
              ]
            }}
        """.trimIndent()

        val extras = parseDetailExtras(raw)
        assertEquals("111", extras.subjectId)
        assertEquals("A movie", extras.description)
        assertEquals(12, extras.seNum)
        assertEquals("987654", extras.resourceId)
        assertEquals(2, extras.dubs.size)
        assertTrue(extras.dubs.first().original)
        assertEquals("Hindi", extras.dubs[1].lanName)
        assertEquals(2, extras.resources.size)
        assertEquals(1, extras.subtitles.size)
    }

    @Test
    fun parsesExtCaptionsPayload() {
        val raw = """
            {"code":0,"data":{"extCaptions":[
              {"lan":"en","lanName":"English","url":"https://cdn.example/en.srt"},
              {"lan":"id","lanName":"Indonesian","url":"https://cdn.example/id.srt"},
              {"lan":"en","lanName":"English duplicate","url":"https://cdn.example/en.srt"}
            ]}}
        """.trimIndent()

        val captions = parseCaptions(raw)
        assertEquals(2, captions.size)
        assertEquals("English", captions[0].label)
        assertEquals("Indonesian", captions[1].label)
    }

    @Test
    fun parsesInlinePlayInfoSubtitlesAndStreamLabels() {
        val raw = """
            {"code":0,"data":{
              "streams":[
                {"format":"mp4","url":"https://cdn.example/720.mp4","resolutions":"720p","id":"77"},
                {"format":"mp4","url":"https://cdn.example/1080.mp4","resolutions":"480,1080p","id":"88"}
              ],
              "subTitleList":[{"lan":"en","lanName":"English","url":"https://cdn.example/en.srt"}]
            }}
        """.trimIndent()

        val info = parsePlayInfo(raw)
        assertEquals(2, info?.streams?.size)
        assertEquals("1080p", info?.streams?.get(1)?.label)
        assertEquals("77", info?.streams?.first()?.streamKey)
        assertEquals(1, info?.subTitleList?.size)
        assertEquals(1, parsePlaySubtitles(raw).size)
    }

    @Test
    fun parsesListAndArrayDataShapes() {
        val listRaw = """{"code":0,"data":{"list":[{"subjectId":"1","title":"A","cover":"https://x/a.jpg"}]}}"""
        assertEquals(listOf("A"), parseMovieBoxPage(listRaw).map { it.title })

        val arrayRaw = """{"code":0,"data":[{"subjectId":"2","title":"B","cover":"https://x/b.jpg"}]}"""
        assertEquals(listOf("B"), parseMovieBoxPage(arrayRaw).map { it.title })
    }

    @Test
    fun derivesResourcesFromLanguagesAndSubjectType() {
        val raw = """
            {"code":0,"data":{"subjectId":"9","subjectType":2,"languages":[
              {"type":"resource","subjectId":"123","name":"Server A","totalEpisode":8},
              {"type":"dub","subjectId":"456","name":"Hindi"}
            ]}}
        """.trimIndent()

        val extras = parseDetailExtras(raw)
        assertEquals(1, extras.resources.size)
        assertEquals("123", extras.resourceId)
        assertTrue(extras.isTvShow)
    }

    @Test
    fun normalizesPosterAndTitleAndDropsInvalidItems() {
        val raw = """
            {"code":0,"data":{"items":[
              {"subjectId":"1","title":"Alpha","cover":{"url":"https://x/a.jpg"}},
              {"subjectId":"2","name":"Beta","poster":"//x/b.jpg"},
              {"title":"No id","cover":"https://x/c.jpg"},
              {"subjectId":"3","title":"No poster"}
            ]}}
        """.trimIndent()

        val movies = parseMovieBoxPage(raw)
        assertEquals(2, movies.size)
        assertEquals("Alpha", movies[0].title)
        assertEquals("Beta", movies[1].title)
        assertEquals("https://x/b.jpg", movies[1].posterUrl)
    }

    @Test
    fun parsesHomeFeedRows() {
        val raw = """
            {"code":0,"data":{"items":[
              {"type":"BANNER","title":"Banner","subjects":[]},
              {"type":"SUBJECTS_MOVIE","title":"Film Terbaru","subjects":[
                 {"subjectId":"10","title":"One","cover":{"url":"https://x/1.jpg"},"releaseDate":"2026-01-02"},
                 {"subjectId":"11","title":"Two","poster":{"url":"https://x/2.jpg"}}
              ]},
              {"type":"SUBJECTS_MOVIE","title":"Empty","subjects":[]}
            ]}}
        """.trimIndent()

        val sections = parseMovieBoxSections(raw)
        assertEquals(1, sections.size)
        assertEquals("Film Terbaru", sections[0].title)
        assertEquals(listOf("One", "Two"), sections[0].movies.map { it.title })
        assertEquals("2026", sections[0].movies[0].year)
    }

    @Test
    fun playableStreamsDropDashAndPlaceholders() {
        val streams = listOf(
            PlayStream(format = "DASH", url = "https://cdn/x.mpd", resolutions = "1080", codecName = "hevc"),
            PlayStream(format = "MP4", url = "https://cdn/720-hevc.mp4", resolutions = "720", codecName = "hevc"),
            PlayStream(format = "MP4", url = "https://cdn/720-h264.mp4", resolutions = "720", codecName = "h264"),
            PlayStream(format = "MP4", url = "https://macdn.aoneroom.com/x.mp4", resolutions = "1080", codecName = "h264"),
            PlayStream(format = "MP4", url = "https://cdn/480.mp4", resolutions = "480", codecName = "h264"),
        )

        val playable = streams.playableStreams()

        assertEquals(listOf("720p", "480p"), playable.map { it.label })
        assertEquals("https://cdn/720-h264.mp4", playable.first().url, "H.264 wins on equal resolution")
    }

    @Test
    fun unsupportedCodecsAreDropped() {
        val streams = listOf(
            PlayStream(format = "MP4", url = "https://cdn/av1.mp4", resolutions = "1080", codecName = "av1"),
            PlayStream(format = "MP4", url = "https://cdn/vp9.mp4", resolutions = "1080", codecName = "vp9"),
            PlayStream(format = "MP4", url = "https://cdn/h264.mp4", resolutions = "720", codecName = "h264"),
        ).playableStreams()

        assertEquals(listOf("720p"), streams.map { it.label })
    }

    @Test
    fun autoStreamCapsByNetworkAndPrefersH264() {
        val streams = listOf(
            PlayStream(format = "MP4", url = "https://cdn/1080-hevc.mp4", resolutions = "1080", codecName = "hevc"),
            PlayStream(format = "MP4", url = "https://cdn/720-h264.mp4", resolutions = "720", codecName = "h264"),
            PlayStream(format = "MP4", url = "https://cdn/480-hevc.mp4", resolutions = "480", codecName = "hevc"),
        ).playableStreams()

        assertEquals("https://cdn/720-h264.mp4", streams.autoStream(cellular = false)?.url)
        assertEquals("https://cdn/480-hevc.mp4", streams.autoStream(cellular = true)?.url)
    }

    @Test
    fun derivesResolutionFromResolutionsQualityHeightAndUrl() {
        val raw = """
            {"code":0,"data":{"streams":[
              {"format":"MP4","url":"https://cdn/list.mp4","resolutions":"360,720,1080","quality":"480p"},
              {"format":"MP4","url":"https://cdn/quality.mp4","quality":"720p"},
              {"format":"MP4","url":"https://cdn/height.mp4","height":1080},
              {"format":"MP4","url":"https://cdn/480p/url.mp4"},
              {"format":"MP4","url":"https://cdn/none.mp4"}
            ]}}
        """.trimIndent()

        val streams = parsePlayStreams(raw)

        assertEquals(1080, streams[0].resolution, "the resolutions list wins over quality")
        assertEquals(720, streams[1].resolution)
        assertEquals(1080, streams[2].resolution)
        assertEquals(480, streams[3].resolution, "resolution is read from the URL path")
        assertEquals(0, streams[4].resolution)
        assertEquals("720p", streams[1].label)
        assertEquals("MP4", streams[4].label)
    }

    @Test
    fun keepsDistinctZeroResolutionStreams() {
        val streams = listOf(
            PlayStream(format = "MP4", url = "https://cdn/a.mp4"),
            PlayStream(format = "MP4", url = "https://cdn/b.mp4"),
            PlayStream(format = "MP4", url = "https://cdn/a.mp4"),
        )

        val playable = streams.playableStreams()

        assertEquals(2, playable.size)
        assertEquals(listOf("https://cdn/a.mp4", "https://cdn/b.mp4"), playable.map { it.url })
    }

    @Test
    fun adaptiveHlsCollapsesToSingleAutoStream() {
        val streams = listOf(
            PlayStream(format = "HLS", url = "https://cdn/720/index.m3u8", resolutions = "720"),
            PlayStream(format = "HLS", url = "https://cdn/master.m3u8", resolutions = "1080,720,480"),
            PlayStream(format = "MP4", url = "https://cdn/480.mp4", resolutions = "480"),
        )

        val playable = streams.playableStreams()

        assertEquals(3, playable.size)
        assertEquals("https://cdn/720/index.m3u8", playable[0].url)
        assertEquals("https://cdn/480.mp4", playable[1].url)
        assertTrue(playable[1].isAdaptive.not())
        assertEquals("Auto", playable[2].label)
        assertEquals("https://cdn/master.m3u8", playable[2].url)
        assertTrue(playable[2].isAdaptive)
    }

    @Test
    fun parsesSubtitlesAliasFromPlayInfo() {
        val raw = """
            {"code":0,"data":{"subtitles":[
              {"lan":"id","lanName":"Indonesian","url":"https://cdn/id.srt"}
            ]}}
        """.trimIndent()

        val subs = parsePlaySubtitles(raw)

        assertEquals(1, subs.size)
        assertEquals("Indonesian", subs.first().label)
    }

    @Test
    fun parsesSeasonInfo() {
        val raw = """
            {"code":0,"data":{"seasons":[
              {"se":1,"maxEp":24},
              {"se":2,"maxEp":23},
              {"se":3,"maxEp":0}
            ]}}
        """.trimIndent()

        assertEquals(listOf(MovieBoxSeason(1, 24), MovieBoxSeason(2, 23)), parseSeasons(raw))
    }

    @Test
    fun dedupeSuffixesRepeatedLanguages() {
        val input = listOf(
            MovieBoxSubtitle("en", "English", "https://a/1.srt"),
            MovieBoxSubtitle("en", "English", "https://a/2.srt"),
        )
        val result = dedupeSubtitles(input)
        assertEquals(2, result.size)
        assertEquals("English", result[0].label)
        assertEquals("English (2)", result[1].label)
    }

    // ── URL recovery ────────────────────────────────────────────────────

    @OptIn(ExperimentalEncodingApi::class)
    @Test
    fun recoversTrapUrlFromUrlPrefixCookie() {
        val prefix = "https://cdn.example/media/abc/"
        val encoded = Base64.UrlSafe.encode(prefix.encodeToByteArray()).trimEnd('=')
        val cookie = "foo=bar; urlprefix=$encoded:tail"

        val stream = PlayStream(
            format = "MP4",
            url = "https://macdn.aoneroom.com/trap.mp4",
            signCookie = cookie,
        ).recoveredMediaUrl()

        assertEquals("https://cdn.example/media/abc/index.m3u8", stream.url)
        assertEquals(cookie, stream.signCookie, "the cookie must survive recovery")
    }

    @OptIn(ExperimentalEncodingApi::class)
    @Test
    fun recoversCloudFrontPolicyUrlAndIgnoresUndecodableCookies() {
        val policy = """{"Statement":[{"Resource":"https://cdn.example/path/*"}]}"""
        val encoded = Base64.Default.encode(policy.encodeToByteArray())

        assertEquals(
            "https://cdn.example/path/index.m3u8",
            recoverMediaUrlFromSignCookie("CloudFront-Policy=$encoded; CloudFront-Signature=x"),
        )
        assertNull(recoverMediaUrlFromSignCookie("foo=bar"))
        assertNull(recoverMediaUrlFromSignCookie(""))
    }

    @OptIn(ExperimentalEncodingApi::class)
    @Test
    fun recoversStreamUrlWhileParsingPlayInfo() {
        val encoded = Base64.UrlSafe
            .encode("https://cdn.example/real/".encodeToByteArray())
            .trimEnd('=')
        val raw = """
            {"code":0,"data":{"streams":[
              {"format":"MP4","url":"https://macdn.aoneroom.com/trap.mp4","signCookie":"urlprefix=$encoded"}
            ]}}
        """.trimIndent()

        val stream = parsePlayStreams(raw).single()

        assertEquals("https://cdn.example/real/index.m3u8", stream.url)
    }

    // ── resource-position fallback ──────────────────────────────────────

    @Test
    fun parsesResourcePositionAndFiltersSeasonEpisodeAndTraps() {
        val raw = """
            {"code":0,"data":{"list":[
              {"resourceId":"11","resourceLink":"https://cdn.example/720.mp4","resolution":"720","signCookie":"c=1","codecName":"h264","se":1,"ep":2,"duration":"95"},
              {"resourceId":"12","resourceLink":"https://cdn.example/1080.mp4","resolution":1080,"se":1,"ep":3},
              {"resourceId":"13","resourceLink":"https://macdn.aoneroom.com/trap.mp4","resolution":"1080","se":1,"ep":2},
              {"resourceId":"14","resourceLink":"","resolution":"1080","se":1,"ep":2}
            ]}}
        """.trimIndent()

        val streams = parseResourcePosition(raw, se = 1, ep = 2)

        assertEquals(1, streams.size)
        assertEquals("https://cdn.example/720.mp4", streams[0].url)
        assertEquals(720, streams[0].resolution)
        assertEquals("c=1", streams[0].signCookie)
        assertEquals("11", streams[0].streamKey)
        assertEquals(95, streams[0].duration)
    }

    // ── tolerant detail parsing ────────────────────────────────────────

    @Test
    fun parsesDetailArrayDataRatingsCountryAndDuration() {
        val raw = """
            {"code":0,"data":[{
              "subjectId":"77",
              "title":"Test",
              "ratings":{"imdb":8.4,"douban":{"value":7.9}},
              "countryName":["United States","Indonesia"],
              "duration":7200
            }]}
        """.trimIndent()

        val extras = parseDetailExtras(raw)

        assertEquals("77", extras.subjectId)
        assertEquals("8.4", extras.rating)
        assertEquals("United States, Indonesia", extras.countryName)
        assertEquals(120, extras.durationMinutes)
    }

    @Test
    fun parsesDurationTextVariants() {
        fun minutes(duration: String): Int =
            parseDetailExtras("""{"data":{"subjectId":"1","duration":$duration}}""").durationMinutes

        assertEquals(125, minutes("\"2h 5m\""))
        assertEquals(95, minutes("\"01:35:00\""))
        assertEquals(120, minutes("\"7200\""))
        assertEquals(90, minutes("90"))
    }

    @Test
    fun parsesDetailEntryMapsForDubsAndCaptions() {
        val raw = """
            {"data":{
              "subjectId":"9",
              "dubs":{"eng":{"subjectId":"91","lanName":"English"},"ind":{"subjectId":"92","lanName":"Indonesian"}},
              "subTitleList":{"en":{"lan":"en","lanName":"English","url":"https://cdn.example/en.srt"}}
            }}
        """.trimIndent()

        val extras = parseDetailExtras(raw)

        assertEquals(listOf("91", "92"), extras.dubs.map { it.subjectId })
        assertEquals(1, extras.subtitles.size)
    }

    @Test
    fun parsesPlayInfoSubtitleMapAndFlexibleStreamScalars() {
        val raw = """
            {"code":0,"data":{
              "streams":[{"url":"https://cdn.example/x.mp4","duration":"125","size":12345,"id":77}],
              "subTitleList":{"en":{"lan":"en","lanName":"English","url":"https://cdn.example/en.srt"}}
            }}
        """.trimIndent()

        val info = parsePlayInfo(raw)

        assertEquals(125, info?.streams?.first()?.duration)
        assertEquals("12345", info?.streams?.first()?.size)
        assertEquals("77", info?.streams?.first()?.streamKey)
        assertEquals(1, info?.subTitleList?.size)
    }

    @Test
    fun parsesCaptionArrayData() {
        val raw = """
            {"code":0,"data":[{"lan":"en","lanName":"English","url":"https://cdn.example/en.srt"}]}
        """.trimIndent()

        assertEquals(1, parseCaptions(raw).size)
    }

    // ── helpers used by the client ─────────────────────────────────────

    @Test
    fun boundedCacheEvictsLeastRecentlyUsed() {
        val cache = MovieBoxBoundedCache<String, Int>(2)
        cache.put("a", 1)
        cache.put("b", 2)
        assertEquals(1, cache["a"], "reading a makes it the most recent")
        cache.put("c", 3)

        assertEquals(2, cache.size)
        assertNull(cache["b"])
        assertEquals(3, cache["c"])
    }

    @Test
    fun selectsDubTargetsByLanguagePriorityAndCap() {
        val dubs = listOf(
            MovieBoxDub("1", "English", true),
            MovieBoxDub("1", "English duplicate"),
            MovieBoxDub("2", "Indonesian"),
            MovieBoxDub("3", "Hindi"),
            MovieBoxDub("4", "Subtitle English"),
        )

        val targets = selectDubTargets(dubs, activeSubjectId = "3", max = 2)

        assertEquals(listOf("4", "1"), targets.map { it.subjectId })
    }

    @Test
    fun rotatesHostsAndCapsAttempts() {
        assertEquals(listOf(2, 3, 0), hostOrder(startIndex = 2, hostCount = 4, maxHosts = 3))
        assertEquals(listOf(1, 0), hostOrder(startIndex = 3, hostCount = 2, maxHosts = 3))
        assertTrue(hostOrder(startIndex = 0, hostCount = 0, maxHosts = 3).isEmpty())
    }

    @Test
    fun readsBffErrorCodes() {
        assertEquals(404, bffErrorCode("""{"error":"404","body":"gone"}"""))
        assertEquals(0, bffErrorCode("""{"code":0,"data":{}}"""))
        assertNull(bffErrorCode("not json"))
    }

    // ── TV BFF, ordering and subtitle ids ──────────────────────────────

    @Test
    fun parsesTvBffResourcesWithMetadataAndDedupesSharedUrls() {
        val raw = """
            {"code":0,"data":{"streams":[],"title":"Project Hail Mary_360P","resources":[
              {"url":"https://bcdnt.hakunaymatata.com/bt/x.mp4?sign=a","duration":5029,"resolution":"360p","codec":"h264","resourceId":"11"},
              {"url":"https://bcdnt.hakunaymatata.com/convert-h264/y.mp4?sign=b","duration":9391,"resolution":"480p","codec":"h264","resourceId":"12"},
              {"url":"https://bcdnt.hakunaymatata.com/convert-h264/y.mp4?sign=b","duration":9391,"resolution":"1080p","codec":"h264","resourceId":"13"},
              {"url":"https://bcdnt.hakunaymatata.com/resource/z.mp4?sign=c","duration":9391,"resolution":"2160p","codec":"hevc","resourceId":"14"},
              {"url":"https://macdn.aoneroom.com/preview/trap.mp4","duration":23,"resolution":"360p","codec":"h264","resourceId":"15"}
            ]}}
        """.trimIndent()

        val streams = parseTvPlayStreams(raw)

        assertEquals(3, streams.size)
        assertEquals(360, streams[0].resolution)
        assertEquals("h264", streams[0].codecName)
        assertEquals("11", streams[0].streamKey)
        assertEquals(480, streams[1].resolution)
        assertEquals("12", streams[1].streamKey)
        assertTrue(streams[1].isH264)
        assertEquals(2160, streams[2].resolution)
        assertEquals("hevc", streams[2].codecName)
        assertEquals(9391, streams[1].duration)
    }

    @Test
    fun ordersH264FirstAndCollectsSubtitleIdsFromMobileThenTv() {
        val dash = PlayStream(format = "DASH", url = "https://sbcdn5.example/index.mpd", codecName = "hevc", id = "900")
        val tv = listOf(
            PlayStream(format = "MP4", url = "https://bcdnt.example/480.mp4", codecName = "h264", id = "1", resolutions = "480"),
            PlayStream(format = "MP4", url = "https://bcdnt.example/360.mp4", codecName = "h264", id = "2", resolutions = "360"),
            PlayStream(format = "MP4", url = "https://bcdnt.example/2160.mp4", codecName = "hevc", id = "3", resolutions = "2160"),
        )
        val web = listOf(
            PlayStream(format = "MP4", url = "https://macdn.example/720.mp4", codecName = "h264", id = "w", resolutions = "720"),
        )
        val mirror = listOf(
            PlayStream(format = "MP4", url = "https://bcdn6.example/mirror.mp4", codecName = "h264", id = "m", resolutions = "1080"),
        )

        val ordered = orderPlaybackCandidates(mobile = listOf(dash), web = web, tv = tv, mirrors = mirror)

        assertEquals(
            listOf("480", "360", "720", "2160", "1080"),
            ordered.map { it.resolution.toString() },
        )
        assertTrue(ordered.none { it.format == "DASH" }, "DASH cannot reach the player")

        val mobileRaw = """{"code":0,"data":{"streams":[{"id":"2100815373565056176","format":"DASH","url":"https://sbcdn5.example/index.mpd","codecName":"hevc"}]}}"""
        val tvRaw = """
            {"code":0,"data":{"resources":[
              {"url":"https://bcdnt.example/480.mp4","resolution":"480p","codec":"h264","resourceId":"12"},
              {"url":"https://bcdnt.example/360.mp4","resolution":"360p","codec":"h264","resourceId":"11"},
              {"url":"https://bcdnt.example/2160.mp4","resolution":"2160p","codec":"hevc","resourceId":"14"},
              {"url":"https://bcdnt.example/extra.mp4","resolution":"720p","codec":"h264","resourceId":"15"}
            ]}}
        """.trimIndent()

        val ids = collectSubtitleStreamIds(mobileRaw, tvRaw)

        assertEquals("2100815373565056176", ids.first(), "mobile streamId is the primary caption key")
        assertEquals(listOf("2100815373565056176", "12", "11", "14"), ids, "TV resourceIds follow, capped at four")
    }

    @Test
    fun parsesResourceMirrorMetadataForPlayback() {
        val raw = """
            {"code":0,"data":{"list":[
              {"resourceLink":"https://bcdn6.hakunaymatata.com/bt/x.mp4?sign=a","size":"292562546","resolution":360,"codecName":"hevc","duration":9391,"resourceId":"7905","se":0,"ep":0},
              {"resourceLink":"","size":"10","resolution":1080,"resourceId":"0"}
            ]}}
        """.trimIndent()

        val mirrors = parseResourceMirrors(raw)

        assertEquals(1, mirrors.size)
        assertEquals(360, mirrors[0].toPlayStream().resolution)
        assertEquals("hevc", mirrors[0].toPlayStream().codecName)
        assertEquals("7905", mirrors[0].toPlayStream().streamKey)
        assertEquals("292562546", mirrors[0].toPlayStream().size)
        assertEquals(9391, mirrors[0].duration)
    }
}
