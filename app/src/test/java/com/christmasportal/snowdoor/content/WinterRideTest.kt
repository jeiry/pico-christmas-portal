package com.christmasportal.snowdoor.content

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class WinterRideTest {
    private val w=SnowWindow(Point(0f,1.51f,-2.1f),0f,1.48f,1.15f,WindowSource.WALL)
    private val s=Spot(Kind.MINI,"table",Point(-.9f,.73f,-1.15f),0f,.36f)
    @Test fun crossesOnlyInTheSkyAndPassesCenterAtDrop() {
        assertNull(flyby(-3.01f));assertNull(flyby(14.01f))
        var last= -10f
        for(i in 0..90){
            val p=flyby(i*.1f)!!.p
            assertTrue(p.x>last && p.y>.48f && p.z< -3f)
            last=p.x
        }
        assertEquals(0f,flyby(5.36f)!!.p.x,.01f)
        assertTrue(abs(deerHeight(0f,0)-deerHeight(0f,1))>.04f)
    }
    @Test fun parcelEndsOnTheSnowInFrontOfTheMiniature() {
        assertNull(landing(w,s,4.4f))
        assertNull(landing(w,s.copy(kind=Kind.TREE),6f))
        val p=landing(w,s,8f)!!
        assertEquals(.73f+.19f*.36f,p.y,.001f)
        assertTrue(p.distance(s.point)<.36f*.43f)
        assertEquals(p,landing(w,s,18f))
    }
    @Test fun parcelAvoidsHeadSpace() {
        assertNull(landing(w,s.copy(point=Point(0f,.73f,1.84f)),6.28f))
    }
    @Test fun rugRequiresSupport() {
        val f=Surface("f","FLOOR","HORIZONTAL_UPWARD",listOf(Point(-1f,0f,-2f),Point(1f,0f,-2f),
            Point(1f,0f,0f),Point(-1f,0f,0f)),listOf(0,1,2,0,2,3))
        assertNull(floorRug(emptyList(),emptyList()))
        assertNotNull(floorRug(listOf(f),emptyList()))
        assertNull(floorRug(listOf(f.copy(points=f.points.map { it.copy(x=.28f*it.x) })),emptyList()))
    }
}
