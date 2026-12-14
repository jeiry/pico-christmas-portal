package com.christmasportal.snowdoor.content

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class StarRecallTest {
    @Test fun initiallyHiddenAndTimeoutNeverInterruptsDragOrPin(){
        val g=StarRecall()
        assertFalse(g.visible(0,false))
        g.show(250)
        assertTrue(g.visible(9249,false))
        assertFalse(g.visible(9250,false))
        g.show(10000)
        assertTrue(g.visible(18999,true))
        assertTrue(g.visible(22000,true))
        assertTrue(g.visible(30000,false))
        assertFalse(g.visible(31000,false))
    }

    private fun sign(spread:Float=.047f,top:Float=.165f,ring:Float=.082f,little:Float=.072f,
                     base:Float=.086f,littleBase:Float=.075f)=victory(
        Point(0f,0f,0f),Point(base,0f,0f),Point(top,0f,-spread/2),
        Point(.088f,0f,0f),Point(.161f,0f,spread/2),
        Point(.082f,0f,0f),Point(ring,0f,0f),Point(littleBase,0f,0f),Point(little,0f,0f))

    @Test fun sidewaysVUsesIndividualKnuckles(){
        assertEquals(true,sign())
        assertEquals(false,sign(spread=.025f,top=.161f))
        assertEquals(false,sign(top=.11f))
        assertEquals(false,sign(base=.114f))
        assertEquals(false,sign(littleBase=.049f))
        assertEquals(false,sign(little=.16f,ring=.16f))
        assertEquals(false,sign(ring=.117f))
        assertNull(sign(base=0f))
        assertNull(sign(top=Float.NaN))
    }

    private fun VictoryHold.frames(a:Long,b:Long,l:Boolean?=true,r:Boolean?=true)=
        (a..b step 50L).map { update(it,it,l,r) }.filter { it!=RecallSignal.NONE }

    @Test fun singleAlternatingAndOpenHandsNeverSummon(){
        val v=VictoryHold()
        assertTrue(v.frames(0,2550,true,null).isEmpty())
        assertTrue(v.frames(2600,4850,false,true).isEmpty())
        assertTrue(v.frames(4900,7300,true,false).isEmpty())
        assertTrue(v.frames(7350,9450,false,false).isEmpty())
        for(i in 9500L..14100L step 50L)
            assertEquals(RecallSignal.NONE,v.update(i,i,i%100==0L,i%100!=0L))
    }
    @Test fun onlySimultaneousTimeCountsAndRecastFiresOnce(){
        val v=VictoryHold()
        assertTrue(v.frames(0,700,true,false).isEmpty())
        assertTrue(v.frames(750,1700).isEmpty())
        assertEquals(4,v.progress(1700))
        assertEquals(listOf(RecallSignal.BOTH_V),v.frames(1750,1750))
        assertEquals(5,v.progress(1750))
        assertTrue(v.frames(1800,2700).isEmpty())
        assertEquals(listOf(RecallSignal.REFIT),v.frames(2750,2750))
        assertTrue(v.frames(8600,14000).isEmpty())
    }
    @Test fun missingTrackingCancelsRefitAndCannotRearm(){
        val v=VictoryHold()
        assertEquals(listOf(RecallSignal.BOTH_V),v.frames(0,1350))
        assertTrue(v.frames(1400,2700,null,null).isEmpty())
        assertTrue(v.frames(2750,5250).isEmpty())
        assertTrue(v.frames(5300,6300,false,null).isEmpty())
        assertTrue(v.frames(6350,9000).isEmpty())
        assertTrue(v.frames(9050,9300,false,false).isEmpty())
        assertTrue(v.frames(9350,11900).isEmpty())
        assertTrue(v.frames(11950,12300,false,false).isEmpty())
        assertEquals(listOf(RecallSignal.BOTH_V,RecallSignal.REFIT),v.frames(12350,14550))
    }
    @Test fun repeatedDataPauseOrGrabbingCannotFinishTheTimer(){
        val v=VictoryHold()
        assertTrue(v.frames(0,950).isEmpty())
        assertEquals(RecallSignal.NONE,v.update(1280,950,true,true))
        assertEquals(0,v.progress(1280))
        assertTrue(v.frames(1300,2200).isEmpty())
        v.interrupt()
        assertTrue(v.frames(2250,3100).isEmpty())
        assertTrue(v.frames(3150,3150,true,false).isEmpty())
        assertTrue(v.frames(3200,4100).isEmpty())
        assertEquals(listOf(RecallSignal.BOTH_V),v.frames(4150,4400))
        v.interrupt()
        assertTrue(v.frames(4450,7000).isEmpty())
    }
    @Test fun heldAcrossSuccessfulAndRejectedFitsNeedsBothHandsReleased(){
        val v=VictoryHold()
        val first=listOf(RecallSignal.BOTH_V,RecallSignal.REFIT)
        assertEquals(first,v.frames(0,2000))
        for(start in listOf(7100L,11600L,16400L)){
            assertTrue(v.frames(start,start+2200).isEmpty())
            assertTrue(v.frames(start+2250,start+2680,true,false).isEmpty())
        }
        assertTrue(v.frames(19100,19500,false,false).isEmpty())
        assertEquals(first,v.frames(19550,22000))
    }
}
