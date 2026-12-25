package com.patashot.myapp.presentation.camera.components

import org.junit.Assert.assertEquals
import org.junit.Test

class RecordingDurationFormatTest {

    @Test
    fun `formats zero and negative durations as 00_00`() {
        assertEquals("00:00", formatRecordingDuration(0L))
        assertEquals("00:00", formatRecordingDuration(-500L))
    }

    @Test
    fun `formats sub-minute durations in MM_SS`() {
        assertEquals("00:01", formatRecordingDuration(1_000L))
        assertEquals("00:09", formatRecordingDuration(9_999L))
        assertEquals("00:59", formatRecordingDuration(59_000L))
    }

    @Test
    fun `formats multi-minute durations in MM_SS`() {
        assertEquals("01:00", formatRecordingDuration(60_000L))
        assertEquals("05:42", formatRecordingDuration(342_500L))
        assertEquals("12:05", formatRecordingDuration(725_000L))
    }
}
