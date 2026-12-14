package com.christmasportal.snowdoor.content

import org.junit.Assert.*
import org.junit.Test

class MotionStatsTest {
    @Test fun measuresActualCadenceAcrossWindows() {
        val m=MotionStats()
        for(i in 0..449)assertNull(m.sample(i*1_000_000_000L/90))
        assertEquals("MOTION updatesHz=90 gapsOver22ms=0 maxMs=11",m.sample(5_000_000_000L))
        for(i in 1..149)assertNull(m.sample(5_000_000_000L+i*1_000_000_000L/30))
        assertEquals("MOTION updatesHz=30 gapsOver22ms=150 maxMs=33",m.sample(10_000_000_000L))
    }
}
