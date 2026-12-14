package com.christmasportal.snowdoor.content

import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class HearthTest {
    private fun wall(l:Float,r:Float,type:String="WALL")=Surface("panel"+l,type,"VERTICAL",
        listOf(Point(l,0f,-2f),Point(r,0f,-2f),Point(r,2.68f,-2f),Point(l,2.68f,-2f)),
        listOf(0,1,2,0,2,3))
    private fun run(s:List<Surface>,head:Head=defaultHead)=
        completeShell(s,emptyList(),winterPlan(s,emptyList()),true,head.aim())

    @Test fun entireSillFitsAndSmallWallsCanStillOpen(){
        val w=run(listOf(wall(-.64f,.64f))).window!!
        assertTrue(abs(w.center.x)+.6225f*w.width<.64f)
        assertTrue(w.height*.617f+w.center.y<2.68f)
        assertNull(run(listOf(wall(-.31f,.31f))).window)
    }
    @Test fun overlongBackWallStopsAtCorner(){
        val side=wall(-2.1f,1f).let { a->a.copy(points=a.points.map { Point(.64f,it.y,it.x) }) }
        val w=run(listOf(wall(-2.4f,2.6f),side)).window!!
        assertTrue(w.center.x+w.width*.6225f<.64f)
        assertTrue(w.overlaps(Spot(Kind.GARLAND,"side",Point(w.center.x+.62f*w.width,
            w.center.y,-1.25f),-PI.toFloat()/2,.8f)))
    }
    @Test fun closeViewerGetsSmallerFrame(){
        val eye=defaultHead.copy(eye=Point(0f,1.53f,-1f))
        val w=run(listOf(wall(-2f,2f)),eye).window!!
        assertTrue(w.width<=1.05f && w.height<=.87f)
    }
    @Test fun realTrimStaysInsideWindowAndWallWashAvoidsGlass(){
        val room=run(listOf(wall(-3f,3f),wall(-.81f,.81f,"WINDOW")))
        val w=room.window!!
        assertEquals(WindowSource.PLANE,w.source)
        assertTrue(.625f*w.width<=.81f)
        val wall=room.plan.sheets.first { it.finish==Finish.WALL }
        val light=lightSurface(wall,Texels(2,2,IntArray(4){0xff604426.toInt()}),emptyList(),w)!!
        assertEquals(wall.positions.size,light.uv.size)
        assertTrue(light.uv.all { it.u in 0f..1f && it.v in 0f..1f })
        assertTrue(wall.positions.none { abs(w.across(it))<w.width*.45f && abs(it.y-w.center.y)<w.height*.45f })
    }
    @Test fun handsFreeRequiresStableFacingAndLookingAwayToRepeat(){
        val t=LookTrigger();val p=listOf(Point(0f,1.52f,-4f))
        fun tick(now:Long,h:Head?=defaultHead)=t.tick(now,h,p,true)
        for(i in 0L..14L)assertFalse(tick(i*100))
        assertTrue(tick(1500))
        for(i in 16L..36L)assertFalse(tick(i*100))
        for(i in 37L..40L)assertFalse(tick(i*100,defaultHead.copy(bearing=.4f)))
        for(i in 41L..55L)assertFalse(tick(i*100))
        assertTrue(tick(5600))
    }
    @Test fun noTriggerOnTrackingLossDragOrGlance(){
        val t=LookTrigger()
        val p=listOf(Point(0f,.92f,-2f))
        val h=defaultHead.copy(pitch=atan2(-.60f,2f))
        for(i in 0L..14L)assertFalse(t.tick(i*100,h,p,true))
        assertFalse(t.tick(1500,null,p,true))
        for(i in 16L..29L)assertFalse(t.tick(i*100,h,p,true))
        assertFalse(t.tick(3000,h,p,false))
        assertEquals(0f,t.fill,.001f)
        for(i in 31L..53L)assertFalse(t.tick(i*100,defaultHead,p,true))
    }
}
