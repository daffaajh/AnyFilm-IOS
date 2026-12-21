package com.anyfilm.app.data.provider

import kotlin.test.Test
import kotlin.test.assertEquals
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

        assertEquals(1, playable.size)
        assertEquals("Auto", playable.first().label)
        assertEquals("https://cdn/master.m3u8", playable.first().url)
        assertTrue(playable.first().isAdaptive)
        assertTrue(PlayStream(format = "MP4", url = "https://cdn/480.mp4").isAdaptive.not())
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
}
