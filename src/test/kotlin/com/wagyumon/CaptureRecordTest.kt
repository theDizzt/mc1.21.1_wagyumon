package com.wagyumon

import com.wagyumon.compat.cobblemon.CaptureRecord
import com.wagyumon.compat.cobblemon.CapturePlaces
import com.wagyumon.feature.region.RegionDefinition
import java.util.UUID
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class CaptureRecordTest {
    @Test fun resolvesStoredZoneNumberAndOldNames() {
        val regions = listOf(RegionDefinition(id = "zone39", name = "와일드 존 16"),
            RegionDefinition(id = "zone01", name = "모란교"))
        assertEquals("39", CapturePlaces.number("zone39"))
        assertEquals("와일드존 16", CapturePlaces.label("39", regions))
        assertEquals("와일드존 16", CapturePlaces.label("와일드 존 16", regions))
        assertEquals("모란교", CapturePlaces.label("1", regions))
        assertEquals("모란교", CapturePlaces.label("모란교", regions))
        for (unknown in listOf("", "16", "plains", "minecraft:overworld", "미등록"))
            assertEquals("알 수 없는 장소", CapturePlaces.label(unknown, regions))
    }

    @Test fun validatesOptionalCaptureFields() {
        val record = CaptureRecord(UUID.randomUUID())
        assertNull(record.error())
        assertNull(record.copy(place = "모란교", date = "2024-02-29").error())
        assertNull(record.copy(time = "00:00").error())
        assertNull(record.copy(time = "23:59").error())
        assertNotNull(record.copy(date = "2025-02-29").error())
        assertNotNull(record.copy(time = "24:00").error())
        assertNotNull(record.copy(time = "12:60").error())
        assertNotNull(record.copy(place = "A\nB").error())
    }
}
