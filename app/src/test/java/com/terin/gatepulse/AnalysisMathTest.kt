package com.terin.gatepulse

import com.terin.gatepulse.analysis.extractFeatures
import com.terin.gatepulse.analysis.friendlyLabel
import com.terin.gatepulse.analysis.mad
import com.terin.gatepulse.analysis.median
import com.terin.gatepulse.analysis.secondsToTimecode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class AnalysisMathTest {
    @Test
    fun timecodeMatchesPythonShape() {
        assertEquals("01:02:03.456", secondsToTimecode(3723.456))
    }

    @Test
    fun robustMedianAndMadMatchReferenceDefinition() {
        val values = listOf(1.0, 2.0, 100.0, 3.0, 4.0)
        assertEquals(3.0, median(values), 0.0)
        assertEquals(1.0, mad(values), 0.0)
    }

    @Test
    fun featureExtractionFindsEnergyAndCentroid() {
        val sampleRate = 16000
        val samples = DoubleArray(sampleRate) { sin(2.0 * PI * 1000.0 * it / sampleRate) * 0.25 }
        val (features, _) = extractFeatures(samples, sampleRate, 0, 0.0, 1.0, null)
        assertTrue(features.rms > 0.17)
        assertTrue(features.peak > 0.24)
        assertTrue(features.spectralCentroid in 900.0..1100.0)
    }

    @Test
    fun labelsAreUserFriendly() {
        assertEquals("sharp transient", friendlyLabel("sharp_transient"))
        assertEquals("mechanical or impact like", friendlyLabel("mechanical_or_impact_like"))
    }
}
