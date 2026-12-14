package com.christmasportal.snowdoor.content

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class SnowmanGazeTest {
    private val box=Spot(Kind.MINI,"bed",Point(0f,.26f,-.83f),0f,.30f,CabinBase.BED)
    private val disk=diskPose(1f)
    private val head=Head(Point(0f,1.26f,0f),0f,0f,-.94f)
    private fun facing(h:Head,b:Spot=box,d:DiskPose=disk)=SnowmanGaze().apply { assertTrue(update(0,h,b,d)) }

    @Test fun lowBoxLooksUpEvenWhenViewerLooksDown(){
        val g=facing(head)
        assertTrue(-sin(g.pitch)>.64f)
        assertEquals(g.pitch,facing(head.copy(pitch=.97f,bearing=1.6f)).pitch,.0001f)
        assertEquals(0f,g.yaw,.0001f)
        assertTrue(facing(head,box.copy(point=box.point.copy(y=.82f))).pitch>g.pitch)
        assertTrue(facing(head,box,diskPose(.1f)).pitch<g.pitch)
    }
    @Test fun sideStepAndRollAreMirroredWithoutCopyingPitch(){
        val a=facing(head.copy(eye=head.eye.copy(x=.34f),tilt=.31f))
        val b=facing(head.copy(eye=head.eye.copy(x=-.34f),tilt=-.31f))
        assertTrue(a.yaw>.35f && a.roll>.15f)
        assertEquals(-a.yaw,b.yaw,.0001f)
        assertEquals(-a.roll,b.roll,.0001f)
    }
    @Test fun everyCabinAngleFacesTheEyeFromTheMovingNeck(){
        for(i in 0..360 step 5){
            val a=i*PI.toFloat()/180
            val g=facing(head,box.copy(yaw=a))
            val z=box.scale*(disk.z+FIGURE_Z*disk.scale)
            val bearing=atan2(-sin(a)*z,.83f-cos(a)*z)
            assertEquals(0f,arc(g.yaw+a-bearing),.0001f)
            assertTrue(abs(arc(g.yaw-g.bodyYaw))<.79f)
        }
    }
    @Test fun nearVerticalGazeIsLimitedAndInvalidFramesFreeze(){
        val g=facing(head.copy(eye=Point(0f,1.62f,-.78f),tilt=1f))
        assertEquals(-1.17f,g.pitch,.0001f)
        assertEquals(.42f,g.roll,.0001f)
        assertFalse(g.update(20,head.copy(eye=Point(Float.NaN,1f,0f)),box,disk))
        assertEquals(-1.17f,g.pitch,.0001f)
    }
    @Test fun smoothingTakesShortestPathAtBackOfHouse(){
        val h=head.copy(eye=Point(.02f,1.38f,-1.43f))
        val g=facing(h)
        val previous=g.yaw
        g.update(30,h.copy(eye=h.eye.copy(x=-.02f)),box,disk)
        assertTrue(abs(arc(previous-g.yaw)) in .001f.. .035f)
        assertTrue(cos(g.yaw)<-.99f)
    }
}
