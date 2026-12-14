package com.christmasportal.snowdoor.content

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.PI

class WinterSoundTest {
    private val w=SnowWindow(Point(0f,1.5f,-2f),0f,1.5f,1.15f,WindowSource.WALL)
    @Test fun oneWhistlePerApproachAndSilentEnds(){
        val mix=TrainMix()
        for(length in listOf(17f,22f))for(rate in listOf(.83f,1f,1.19f)){
            mix.reset()
            val hits=(0..(length*30/rate).toInt()).count { mix.whistle(it*rate/(length*30)) }
            assertEquals(1,hits)
        }
        mix.reset()
        assertFalse(mix.whistle(.57f))
        assertEquals(0f,mix.level(-36f,0f),0f)
        assertEquals(0f,mix.level(26f,1f),0f)
        assertEquals(1f,mix.level(0f,.44f),.0001f)
        assertTrue(mix.level(20f,.7f)<mix.level(-10f,.24f))
    }
    @Test fun worldLockedWindowMovesBetweenEarsWhenTurning() {
        val a=earLevels(defaultHead.copy(bearing=1.0f),w.center,1f)
        val b=earLevels(defaultHead.copy(bearing=-1.0f),w.center,1f)
        assertTrue(a.first>a.second && b.first<b.second)
        assertEquals(a.first,b.second,.001f)
        assertEquals(a.second,b.first,.001f)
        assertEquals(.6f to .6f,earLevels(null,w.center,.6f))
    }
    @Test fun bellsMoveWithSleighAndFadeBeforeRemoval(){
        assertTrue(bellSource(w,0f).first.x<0f)
        assertTrue(bellSource(w,8f).first.x>0f)
        assertEquals(0f,bellSource(w,-2.5f).second,0f)
        assertEquals(1f,bellSource(w,4f).second,0f)
        assertEquals(0f,bellSource(w,13.7f).second,0f)
        assertEquals(0f,bellSource(w,17f).second,0f)
        val side=w.copy(yaw=PI.toFloat()/2)
        assertTrue(bellSource(side,0f).first.z>bellSource(side,8f).first.z)
    }
}
