package com.highwaydash.app

import com.highwaydash.app.core.GeoPoint
import com.highwaydash.app.game.BodyStyle
import com.highwaydash.app.route.Difficulty
import com.highwaydash.app.route.DifficultyGrade
import com.highwaydash.app.route.RoadClass
import com.highwaydash.app.route.RouteSource
import com.highwaydash.app.route.Track
import com.highwaydash.app.route.TrackBuilder
import com.highwaydash.app.route.TrackPoint
import androidx.compose.ui.graphics.Color
import com.highwaydash.app.game.CarSpec
import kotlin.math.cos
import kotlin.math.sin

object TestTracks {

    val testCar = CarSpec(
        id = "test",
        name = "테스트카",
        tagline = "",
        body = BodyStyle.COUPE,
        topSpeedKmh = 252, // 70 m/s
        accel = 8.0,
        handling = 1.0,
        durability = 1.0,
        bodyColor = Color.Red,
        accentColor = Color.DarkGray,
    )

    /** 곡률 0인 직선 트랙. */
    fun straight(lengthM: Double = 5000.0, lanes: Int = 3, laneWidth: Double = 3.5): Track {
        val step = 3.0
        val n = (lengthM / step).toInt()
        val pts = (0..n).map { i ->
            TrackPoint(s = i * step, x = 0.0, y = i * step, heading = 0.0, curvature = 0.0)
        }
        return Track(
            id = "straight-$lanes",
            label = "코스 1",
            fromName = "A",
            toName = "B",
            roadClass = if (lanes >= 3) RoadClass.MOTORWAY else RoadClass.NATIONAL,
            lanes = lanes,
            laneWidthM = laneWidth,
            points = pts,
            difficulty = Difficulty(0.1, DifficultyGrade.EASY, 9999.0, 0.0),
            source = RouteSource.OFFLINE,
            realDistanceMeters = lengthM,
            meanSpeedKmh = 60.0,
            startPoint = GeoPoint(37.0, 127.0),
            endPoint = GeoPoint(37.0, 127.1),
        )
    }

    /** 일정 곡률(반지름 radius)로 도는 트랙. 곡률이 양수면 우회전. */
    fun curved(radius: Double, sweepDeg: Double = 90.0, lanes: Int = 3): Track {
        val step = 3.0
        val length = Math.toRadians(sweepDeg) * radius
        val n = (length / step).toInt()
        val k = (1.0 / radius).coerceAtMost(TrackBuilder.MAX_CURVATURE)
        val pts = (0..n).map { i ->
            val s = i * step
            val theta = s / radius
            TrackPoint(
                s = s,
                x = radius * (1 - cos(theta)),
                y = radius * sin(theta),
                heading = theta,
                curvature = k,
            )
        }
        return Track(
            id = "curve-$radius",
            label = "코스 2",
            fromName = "A",
            toName = "B",
            roadClass = RoadClass.MOTORWAY,
            lanes = lanes,
            laneWidthM = 3.5,
            points = pts,
            difficulty = Difficulty(0.8, DifficultyGrade.HARD, radius, 90.0),
            source = RouteSource.OFFLINE,
            realDistanceMeters = length,
            meanSpeedKmh = 55.0,
            startPoint = GeoPoint(37.0, 127.0),
            endPoint = GeoPoint(37.1, 127.1),
        )
    }

    /** 위경도 경로(직선)로 RouteGeometry를 만든다. */
    fun straightRoute(lengthM: Double = 4000.0, meanSpeedKmh: Double = 55.0): com.highwaydash.app.route.RouteGeometry {
        val step = 25.0
        val n = (lengthM / step).toInt()
        val pts = (0..n).map { i -> GeoPoint(37.0 + (i * step) / 110_540.0, 127.0) }
        return com.highwaydash.app.route.RouteGeometry(
            id = "test-route",
            label = "코스 1",
            fromName = "A",
            toName = "B",
            points = pts,
            distanceMeters = lengthM,
            durationSeconds = lengthM / (meanSpeedKmh / 3.6),
            meanSpeedKmh = meanSpeedKmh,
            source = RouteSource.OFFLINE,
        )
    }

    /** 사인 곡선 경로(좁고 굽은 지방도 느낌). */
    fun wavyRoute(lengthM: Double = 4000.0, amplitude: Double = 90.0, wavelength: Double = 500.0): com.highwaydash.app.route.RouteGeometry {
        val step = 15.0
        val n = (lengthM / step).toInt()
        val pts = (0..n).map { i ->
            val y = i * step
            val x = amplitude * sin(2 * Math.PI * y / wavelength)
            GeoPoint(37.0 + y / 110_540.0, 127.0 + x / (111_320.0 * cos(Math.toRadians(37.0))))
        }
        return com.highwaydash.app.route.RouteGeometry(
            id = "wavy-route",
            label = "코스 3",
            fromName = "A",
            toName = "B",
            points = pts,
            distanceMeters = lengthM,
            durationSeconds = lengthM / (45.0 / 3.6),
            meanSpeedKmh = 45.0,
            source = RouteSource.OFFLINE,
        )
    }
}
