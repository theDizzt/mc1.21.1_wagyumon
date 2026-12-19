package com.wagyumon

import com.wagyumon.compat.cobblemon.CaptureRecord
import java.util.UUID
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class CaptureRecordTest {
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
