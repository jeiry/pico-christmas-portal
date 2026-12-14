package com.christmasportal.snowdoor.content

import org.junit.Test
import org.junit.Assert.*
import java.io.File
import kotlin.math.*
import kotlin.random.Random

class PassScheduleTest{
    private val bytes=File("src/main/assets/snow/trips.bin").readBytes()
    private val clips=passages(bytes)
    @Test fun dayInTheWindow(){
        val s=PassSchedule(clips,Random(1225))
        val last=mutableMapOf<String,Long>()
        val history=ArrayDeque<String>()
        var active=0
        var maxQuiet=0L;var quiet=0L
        for(ms in 0L..86400000L step 100L){
            val started=s.tick(ms,false)
            val c=s.current
            if(c!=null){
                active++
                assertTrue(s.age>=0f && s.age<c.seconds)
                maxQuiet=max(maxQuiet,quiet);quiet=0
            }else quiet+=100
            if(!started)continue
            val k=c!!.kind
            if(last.isEmpty())assertEquals("train",k)
            assertFalse(k in history)
            history.addFirst(k)
            if(history.size>3)history.removeLast()
            val gap=when(k){"fireworks","plough"->1200000;"sleigh"->210000;else->88000}
            last.put(k,ms)?.let { assertTrue(ms-it>=gap) }
        }
        println("day active=$active maxQuietMs=$maxQuiet types="+last.size)
        assertEquals(11,last.size)
        assertTrue(maxQuiet<=85200L)
        assertTrue(active in 180000..431999)
    }
    @Test fun storyDefersNewVisitorsWithoutRemovingAnyoneInFlight(){
        val s=PassSchedule(clips,Random(1))
        assertFalse(s.tick(30000,true))
        assertTrue(s.tick(30001,false))
        val train=s.current
        assertFalse(s.tick(37000,true))
        assertSame(train,s.current)
        assertFalse(s.tick(85000,true));assertNull(s.current)
        assertFalse(s.tick(80000000,true));assertNull(s.current)
        assertTrue(s.tick(80000001,false))
        assertFalse(s.tick(80000002,false))
    }
    @Test fun assetsAndMotionBounds(){
        assertEquals(49,clips.size)
        val values=FloatArray(8)
        for(c in clips){
            for((i,name) in c.actors.withIndex()){
                assertTrue(File("src/main/assets/snow/$name.glb").isFile)
                for(frame in 0..c.seconds*c.hz){
                    c.sample(frame.toFloat()/c.hz,i,values)
                    assertTrue(values.all{it.isFinite() && abs(it)<120})
                    for(k in 3..5)assertTrue(values[k]>=0f)
                }
            }
        }
        assertTrue(runCatching { passages(bytes.copyOf(bytes.size-8)) }.isFailure)
    }
    @Test fun sealDoesNotArmWhileWatchingTrain(){
        val w=SnowWindow(Point(0f,1.5f,-3.8f),0f,1.48f,1.15f,WindowSource.WALL)
        val trigger=LookTrigger()
        fun aim(p:Point):Head{
            val eye=Point(0f,1.5f,0f)
            return Head(eye,atan2(p.x,-p.z),0f,atan2(p.y-eye.y,p.distance(eye)))
        }
        val train=aim(w.front(.08f,-.14f,0f))
        val seal=aim(w.sealPoint)
        fun tick(ms:Long,h:Head)=trigger.tick(ms,h,listOf(w.sealPoint),true,sealAngle(w,h))
        for(t in 0L..6000L step 100L)assertFalse(tick(t,train))
        assertEquals(0f,trigger.fill,0f)
        assertTrue((6100L..8000L step 100L).count { tick(it,seal) }==1)
    }
}
