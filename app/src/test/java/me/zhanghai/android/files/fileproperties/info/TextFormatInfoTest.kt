/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.info

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

// Текстовые форматы: GPX и KML, сертификаты (имя), VCF и ICS, субтитры, плейлисты
class TextFormatInfoTest {
    @Test
    fun gpxTrack() {
        val gpx = """<gpx><wpt lat="1" lon="1"/><trk><trkseg>
            <trkpt lat="55.7558" lon="37.6173"><ele>150</ele><time>2024-05-01T10:00:00Z</time></trkpt>
            <trkpt lat="55.7600" lon="37.6200"><ele>140</ele><time>2024-05-01T10:10:00Z</time></trkpt>
            <trkpt lat="55.7650" lon="37.6250"><ele>170</ele><time>2024-05-01T10:20:00Z</time></trkpt>
            </trkseg></trk></gpx>"""
        val stats = parseGpx(gpx.byteInputStream())
        assertEquals(1, stats.tracks)
        assertEquals(3, stats.points)
        assertEquals(1, stats.waypoints)
        assertTrue(stats.lengthMeters in 1100.0..1300.0)
        assertEquals(Instant.parse("2024-05-01T10:00:00Z"), stats.start)
        assertEquals(Instant.parse("2024-05-01T10:20:00Z"), stats.end)
        assertEquals(140.0, stats.minElevation!!, 0.0)
        assertEquals(170.0, stats.maxElevation!!, 0.0)
        assertEquals(30.0, stats.ascentMeters, 0.0)
        assertEquals(55.7558 to 37.6173, stats.startPoint)
    }

    @Test
    fun kmlLineStringAndPoint() {
        val kml = """<kml xmlns="http://www.opengis.net/kml/2.2"><Document>
            <Placemark><Point><coordinates>37.6,55.7,0</coordinates></Point></Placemark>
            <Placemark><LineString><coordinates>37.6173,55.7558,150 37.6200,55.7600,140</coordinates></LineString></Placemark>
            </Document></kml>"""
        val stats = parseKml(kml.byteInputStream())
        assertEquals(1, stats.tracks)
        assertEquals(2, stats.points)
        assertEquals(1, stats.waypoints)
        assertEquals(55.7558 to 37.6173, stats.startPoint)
    }

    @Test
    fun haversine() {
        // Один градус долготы на экваторе — около 111,2 км
        assertEquals(111_195.0, haversineMeters(0.0, 0.0, 0.0, 1.0), 10.0)
    }

    @Test
    fun distinguishedName() {
        val attributes = parseDistinguishedName("CN=Example\\, Inc. Root,O=Example,C=US")
        assertEquals("Example, Inc. Root", attributes["CN"])
        assertEquals("Example", attributes["O"])
        assertEquals("US", attributes["C"])
    }

    @Test
    fun vcardAndCalendar() {
        assertEquals(2, countVcards(sequenceOf("BEGIN:VCARD", "FN:A", "END:VCARD", "begin:vcard", "END:VCARD")))
        val ics = sequenceOf(
            "BEGIN:VCALENDAR", "BEGIN:VTIMEZONE", "DTSTART:19700101T000000", "END:VTIMEZONE",
            "BEGIN:VEVENT", "DTSTART;VALUE=DATE:20240310", "END:VEVENT",
            "BEGIN:VEVENT", "DTSTART;TZID=Europe/Moscow:20240105T100000", "END:VEVENT",
            "BEGIN:VTODO", "END:VTODO", "END:VCALENDAR",
        )
        val stats = parseIcs(ics)
        assertEquals(2, stats.events)
        assertEquals(1, stats.tasks)
        assertEquals(LocalDate.of(2024, 1, 5), stats.first)
        assertEquals(LocalDate.of(2024, 3, 10), stats.last)
    }

    @Test
    fun subtitles() {
        val srt = sequenceOf("1", "00:00:01,000 --> 00:00:02,500", "Hi", "", "2", "00:01:00,000 --> 00:01:03,250", "Bye")
        assertEquals(SubtitleStats(2, Duration.ofMillis(63_250)), subtitleStats(srt, isAss = false))
        val vtt = sequenceOf("WEBVTT", "", "00:05.000 --> 00:07.000 align:start", "Hi")
        assertEquals(SubtitleStats(1, Duration.ofSeconds(7)), subtitleStats(vtt, isAss = false))
        val ass = sequenceOf("[Events]", "Dialogue: 0,0:00:01.00,0:00:04.50,Default,,0,0,0,,Hi")
        assertEquals(SubtitleStats(1, Duration.ofMillis(4_500)), subtitleStats(ass, isAss = true))
        assertNull(parseSubtitleTime("abc"))
    }

    @Test
    fun playlists() {
        val m3u = sequenceOf("#EXTM3U", "#EXTINF:123,Song", "music/a.mp3", "", "http://radio.example/stream")
        assertEquals(listOf("music/a.mp3", "http://radio.example/stream"), playlistEntries(m3u, isPls = false))
        val pls = sequenceOf("[playlist]", "File1=a.mp3", "Title1=A", "file2 = b.mp3", "NumberOfEntries=2")
        assertEquals(listOf("a.mp3", "b.mp3"), playlistEntries(pls, isPls = true))
    }
}
