/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.info

import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.extension
import me.zhanghai.android.files.provider.common.newInputStream
import org.xml.sax.Attributes
import java.io.InputStream
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt

// Раздел «GPS-трек»: GPX (trk, rte, wpt) и KML (LineString, gx:Track, Point), KMZ — KML в ZIP. Длина — по
// соседним точкам сегмента, набор высоты — сумма подъёмов, время — самое раннее и позднее
internal object TrackInfoReader : FileInfoReader {
    override suspend fun read(file: FileItem): List<InfoField> {
        val path = file.path
        val stats = when (file.extension.lowercase().substringAfterLast('.')) {
            "gpx" -> path.newInputStream().use { parseGpx(it) }
            "kml" -> path.newInputStream().use { parseKml(it) }
            else -> path.useZipEntry({ it.lowercase().endsWith(".kml") }) { parseKml(it) }
        } ?: return emptyList()

        return buildList {
            if (stats.tracks > 0) addNumber(R.string.file_properties_info_tracks, stats.tracks.toLong())
            if (stats.points > 0) addNumber(R.string.file_properties_info_track_points, stats.points.toLong())
            if (stats.waypoints > 0) addNumber(R.string.file_properties_info_waypoints, stats.waypoints.toLong())
            if (stats.lengthMeters > 0) this += field(R.string.file_properties_info_length, distanceText(stats.lengthMeters))
            addTime(R.string.file_properties_info_start, stats.start)
            addTime(R.string.file_properties_info_end, stats.end)
            if (stats.start != null && stats.end != null && stats.end > stats.start) {
                this += field(R.string.file_properties_media_duration, InfoText.Span(Duration.between(stats.start, stats.end)))
            }
            if (stats.minElevation != null && stats.maxElevation != null) {
                val range = "${stats.minElevation.roundToLong()}–${stats.maxElevation.roundToLong()}"
                this += field(R.string.file_properties_info_elevation, res(R.string.file_properties_info_m_format, range))
            }
            if (stats.ascentMeters > 0) {
                this += field(
                    R.string.file_properties_info_ascent,
                    res(R.string.file_properties_info_m_format, InfoText.Number(stats.ascentMeters.roundToLong())),
                )
            }
            stats.startPoint?.let { (latitude, longitude) ->
                this += field(
                    R.string.file_properties_media_address,
                    res(R.string.file_properties_media_coordinates_format, latitude, longitude),
                    copyText = "$latitude, $longitude",
                    location = latitude to longitude,
                )
            }
        }
    }
}

// До километра — метры целыми, дальше — километры с одним знаком
internal fun distanceText(meters: Double): InfoText =
    if (meters < 1000) {
        res(R.string.file_properties_info_m_format, InfoText.Number(meters.roundToLong()))
    } else {
        res(R.string.file_properties_info_km_format, InfoText.Decimal(meters / 1000, 1))
    }

internal data class TrackStats(
    val tracks: Int,
    val points: Int,
    val waypoints: Int,
    val lengthMeters: Double,
    val start: Instant?,
    val end: Instant?,
    val minElevation: Double?,
    val maxElevation: Double?,
    val ascentMeters: Double,
    val startPoint: Pair<Double, Double>?,
)

internal fun parseGpx(input: InputStream): TrackStats {
    val track = TrackAccumulator()
    var latitude: Double? = null
    var longitude: Double? = null
    var elevation: Double? = null
    var time: Instant? = null
    parseXml(input, object : XmlHandler() {
        override fun onStart(name: String, attributes: Attributes) {
            when (name) {
                "trk", "rte" -> {
                    track.tracks++
                    track.startSegment()
                }
                "trkseg" -> track.startSegment()
                "wpt" -> track.waypoints++
                "trkpt", "rtept" -> {
                    latitude = attributes.value("lat")?.toDoubleOrNull()
                    longitude = attributes.value("lon")?.toDoubleOrNull()
                    elevation = null
                    time = null
                }
            }
        }

        override fun onEnd(name: String, text: String) {
            val parent = path.lastOrNull()
            val isPointChild = parent == "trkpt" || parent == "rtept"
            when {
                isPointChild && name == "ele" -> elevation = text.toDoubleOrNull()
                isPointChild && name == "time" -> time = parseIsoDateTime(text, ZoneOffset.UTC)
                name == "trkpt" || name == "rtept" -> {
                    val pointLatitude = latitude
                    val pointLongitude = longitude
                    if (pointLatitude != null && pointLongitude != null) {
                        track.addPoint(pointLatitude, pointLongitude, elevation, time)
                    }
                }
            }
        }
    })
    return track.result()
}

// KML: координаты «долгота,широта[,высота]» через пробелы; gx:Track — пары when и gx:coord «долгота широта высота»
internal fun parseKml(input: InputStream): TrackStats {
    val track = TrackAccumulator()
    val times = mutableListOf<Instant?>()
    val coordinates = mutableListOf<List<Double>>()
    parseXml(input, object : XmlHandler() {
        override fun onStart(name: String, attributes: Attributes) {
            if (name == "Track") {
                times.clear()
                coordinates.clear()
            }
        }

        override fun onEnd(name: String, text: String) {
            when (name) {
                "coordinates" -> when (path.lastOrNull()) {
                    "LineString" -> {
                        track.tracks++
                        track.startSegment()
                        text.split(WHITESPACE).mapNotNull { parseKmlTuple(it, ',') }.forEach { point ->
                            track.addPoint(point[1], point[0], point.getOrNull(2), null)
                        }
                    }
                    "Point" -> track.waypoints++
                }
                "when" -> if (path.lastOrNull() == "Track") times += parseIsoDateTime(text, ZoneOffset.UTC)
                "coord" -> if (path.lastOrNull() == "Track") parseKmlTuple(text.trim(), ' ')?.let { coordinates += it }
                "Track" -> {
                    track.tracks++
                    track.startSegment()
                    coordinates.forEachIndexed { index, point ->
                        track.addPoint(point[1], point[0], point.getOrNull(2), times.getOrNull(index))
                    }
                }
            }
        }
    })
    return track.result()
}

private fun parseKmlTuple(text: String, separator: Char): List<Double>? {
    val values = text.split(separator).filter { it.isNotEmpty() }.map { it.toDoubleOrNull() ?: return null }
    return values.takeIf { it.size >= 2 }
}

// Расстояние по дуге большого круга, метры
internal fun haversineMeters(latitude1: Double, longitude1: Double, latitude2: Double, longitude2: Double): Double {
    val deltaLatitude = Math.toRadians(latitude2 - latitude1)
    val deltaLongitude = Math.toRadians(longitude2 - longitude1)
    val a = sin(deltaLatitude / 2).pow(2) +
        cos(Math.toRadians(latitude1)) * cos(Math.toRadians(latitude2)) * sin(deltaLongitude / 2).pow(2)
    return 2 * EARTH_RADIUS_METERS * asin(sqrt(a.coerceIn(0.0, 1.0)))
}

private class TrackAccumulator {
    var tracks = 0
    var waypoints = 0
    private var points = 0
    private var length = 0.0
    private var start: Instant? = null
    private var end: Instant? = null
    private var minElevation: Double? = null
    private var maxElevation: Double? = null
    private var ascent = 0.0
    private var startPoint: Pair<Double, Double>? = null
    private var previous: Triple<Double, Double, Double?>? = null

    fun startSegment() {
        previous = null
    }

    fun addPoint(latitude: Double, longitude: Double, elevation: Double?, time: Instant?) {
        points++
        if (startPoint == null) startPoint = latitude to longitude
        previous?.let { (previousLatitude, previousLongitude, previousElevation) ->
            length += haversineMeters(previousLatitude, previousLongitude, latitude, longitude)
            if (elevation != null && previousElevation != null && elevation > previousElevation) {
                ascent += elevation - previousElevation
            }
        }
        if (elevation != null) {
            minElevation = minOf(minElevation ?: elevation, elevation)
            maxElevation = maxOf(maxElevation ?: elevation, elevation)
        }
        if (time != null) {
            start = start?.let { minOf(it, time) } ?: time
            end = end?.let { maxOf(it, time) } ?: time
        }
        previous = Triple(latitude, longitude, elevation)
    }

    fun result(): TrackStats =
        TrackStats(tracks, points, waypoints, length, start, end, minElevation, maxElevation, ascent, startPoint)
}

private const val EARTH_RADIUS_METERS = 6_371_008.8

private val WHITESPACE = Regex("""\s+""")
