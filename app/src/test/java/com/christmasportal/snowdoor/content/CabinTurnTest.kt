package com.christmasportal.snowdoor.content

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class CabinTurnTest {
    private val w=SnowWindow(Point(0f,1.25f,-2f),0f,.66f,.55f,WindowSource.WALL)
    private val s=Spot(Kind.MINI,"table",Point(0f,.85f,-.70f),0f,.36f)
    private val h=Head(Point(0f,1.3f,0f),0f,0f,-.41f)
    private fun fingers(x:Float=0f,gap:Float=.014f,z:Float=-.65f,wrist:Float=0f)=
        Fingers(Point(x,.97f,z),gap,0f,wrist)
    private fun frame(f:Fingers)=HandsFrame(f,null)
    private fun grab(c:CabinTurn){
        assertNull(c.input(0,h,frame(fingers(gap=.06f))))
        assertEquals(CabinAction.GRAB,c.input(30,h,frame(fingers())))
    }
    @Test fun rotateSettleOnceWithoutSecondNativeTap(){
        val c=CabinTurn(s,w)
        grab(c)
        assertNull(c.startDrag(42))
        c.input(60,h,frame(fingers(.09f)))
        assertEquals(CabinAction.TURN,c.input(80,h,frame(fingers(.09f,.07f))))
        assertNull(c.tap(92))
        repeat(40){c.settle(1/90f)}
        assertEquals(.94f,c.yaw,.01f)
        assertNull(c.finish(99))
        assertEquals(CabinAction.TAP,c.tap(403))
    }
    @Test fun turnByWristOrNativeDrag(){
        val c=CabinTurn(s,w)
        grab(c)
        for(i in 1..4)c.input(30+i*20L,h,frame(fingers(wrist=i*.2f)))
        assertEquals(CabinAction.TURN,c.finish(160))
        assertEquals(CabinAction.GRAB,c.startDrag(600))
        c.drag(-.082f)
        assertEquals(CabinAction.TURN,c.finish(700))
        assertTrue(c.target<0)
    }
    @Test fun releaseBeforeMovementAndStationaryHoldAreDistinct(){
        val c=CabinTurn(s,w)
        grab(c)
        assertEquals(CabinAction.TAP,c.input(75,h,frame(fingers(gap=.05f))))
        val d=CabinTurn(s,w)
        grab(d)
        for(i in 1..11)d.input(30+i*100L,h,frame(fingers(.003f)))
        assertEquals(CabinAction.RECALL,d.input(1190,h,frame(fingers(gap=.045f))))
    }
    @Test fun trackingLossAndJumpsCancelWithoutAdvancing(){
        val c=CabinTurn(s,w)
        grab(c)
        assertEquals(CabinAction.CANCEL,c.input(305,h,null))
        val d=CabinTurn(s,w)
        grab(d)
        assertEquals(CabinAction.CANCEL,d.input(70,h,frame(fingers(.65f))))
    }
    @Test fun remoteHeadAimAndDirectGrip(){
        val c=CabinTurn(s,w)
        val aside=h.copy(bearing=1.5f)
        fun right(open:Boolean)=HandsFrame(null,fingers(.12f,if(open).06f else .012f,-.30f))
        c.input(0,aside,right(true))
        assertNull(c.input(20,aside,right(false)))
        c.input(60,h,right(true))
        assertEquals(CabinAction.GRAB,c.input(100,h,right(false)))
        val d=CabinTurn(s,w)
        d.input(0,aside,frame(fingers(gap=.05f)))
        assertEquals(CabinAction.GRAB,d.input(50,aside,frame(fingers())))
    }
}
