package com.wagyumon.feature.townmap

import org.joml.Vector3f
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class FlightGeometryTest {
    @Test fun cachedGeometryAndDistanceLevels() {
        assertSame(FlightGeometry.floor(true), FlightGeometry.floor(true))
        assertSame(FlightGeometry.crest(false), FlightGeometry.crest(false))
        assertEquals(96, FlightGeometry.floor(true).size)
        assertEquals(84, FlightGeometry.crest(true).size)
        assertEquals(32, FlightGeometry.floor(false).size)
        assertEquals(28, FlightGeometry.crest(false).size)
        assertTrue(FlightGeometry.floor(true).containsAll(FlightGeometry.floor(false)))
        assertTrue(FlightGeometry.crest(true).containsAll(FlightGeometry.crest(false)))
    }

    @Test fun faceWindingMatchesNormalsAndCullingBounds() {
        for (floor in listOf(true, false)) {
            val faces = if (floor) FlightGeometry.floor(true) else FlightGeometry.crest(true)
            for (face in faces) {
                val v = face.corners
                val side = Vector3f(v[1]).sub(v[0])
                val normal = side.cross(Vector3f(v[2]).sub(v[1])).normalize()
                assertEquals(1f, normal.dot(face.normal), .0001f)
                for (point in v) {
                    assertTrue(point.x() * point.x() + point.z() * point.z() <= 1f)
                    val y = point.y() + if (floor) 0f else 2.65f
                    assertTrue(y in 0f..(if (floor) .07f else 3.05f))
                }
            }
        }
    }
}
