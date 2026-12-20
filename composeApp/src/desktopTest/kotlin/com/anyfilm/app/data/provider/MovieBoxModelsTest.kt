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
