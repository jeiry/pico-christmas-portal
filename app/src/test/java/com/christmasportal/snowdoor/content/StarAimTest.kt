package com.christmasportal.snowdoor.content

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class StarAimTest {
    private val front=Surface("front","WALL","VERTICAL",listOf(Point(-2f,0f,-2f),Point(2f,0f,-2f),
        Point(2f,2.7f,-2f),Point(-2f,2.7f,-2f)),listOf(0,1,2,0,2,3))
    private val right=front.copy(id="right",points=front.points.map { Point(2f,it.y,it.x) })
    private val scene=listOf(front,right)
    private fun solve(a:Aim,flat:List<Surface> = scene)=
        completeShell(flat,emptyList(),winterPlan(flat,emptyList()),true,a)
    @Test fun automaticWindowFollowsSeatedEyeWithoutRaisingTheSill() {
        for(y in listOf(.87f,1.20f,1.55f)){
            val aim=defaultHead.copy(eye=Point(0f,y,0f)).aim()
            val w=solve(aim).window!!
            assertTrue(w.width>=1.1f)
            assertEquals(y-.08f,w.center.y,.09f)
            assertTrue(w.center.y<=y+.04f)
        }
    }
    @Test fun headDirectionAtPinchSelectsWall() {
        val h=defaultHead
        assertEquals(-2f,solve(h.aim()).window!!.center.z,.05f)
        val side=headFromPose(h.eye,0f,-.707107f,0f,.707107f)!!
        assertEquals(2f,solve(side.aim()).window!!.center.x,.05f)
        assertNull(solve(side.aim(),listOf(front)).window)
        assertNull(solve(h.copy(bearing=PI.toFloat()).aim()).window)
        assertNull(headFromPose(Point(0f,0f,0f),0f,0f,0f,1f))
    }
    @Test fun monitorsInFrontOfWallAreExcluded() {
        val screen=front.copy(type="SCREEN",id="pc",points=front.points.map { Point(it.x*.48f,it.y,-1f) })
        assertNull(solve(defaultHead.aim(),scene+screen).window)
    }
    @Test fun dragMovesWindowOnSameWallOrAroundCorner() {
        val h=defaultHead
        val drag=StarDrag(h,h.aim())
        val target=drag.update(h,.29f,-.24f)
        assertTrue(target.pinned)
        val w=solve(target).window!!
        assertTrue(w.center.x>.50f && w.center.y>1.63f)
        assertEquals(2f,solve(drag.update(h.copy(bearing=1.53f))).window!!.center.x,.05f)
    }
    @Test fun pocketKeepsHandednessAndFacesSelectedWall() {
        val shot=solve(defaultHead.copy(bearing=1.57f).aim())
        val desk=Spot(Kind.MINI,"table",Point(1f,.72f,-.40f),0f,.31f)
        val map=PocketMap(shot.window!!,defaultHead.eye,desk,null,shot.plan)
        assertTrue(map.project(desk.point).x<0f)
        assertTrue(map.project(shot.window.center).z<-.25f)
        assertTrue(map.walls.isNotEmpty())
    }
    @Test fun sleighLeavesPastTheOldCutoffAndShrinksToASpeck() {
        var last=flyby(9f)!!
        for(i in 91..140){
            val next=flyby(i/10f)!!
            assertTrue(next.size<last.size && next.p.x>last.p.x)
            last=next
        }
        assertTrue(last.p.x>12f && last.size<.0001f)
        assertNull(flyby(14.01f))
    }
    @Test fun sameRailBridgesSmallScanCracksButLeavesLargeGaps() {
        fun rail(x:Float,end:Float)=MapEdge(Point(x,0f,-.22f),Point(end,0f,-.22f))
        val merged=pocketWalls(listOf(rail(-.25f,-.02f),rail(.023f,.29f),rail(.29f,.06f)))
        assertEquals(1,merged.size)
        assertEquals(.54f,merged.first().a.distance(merged.first().b),.002f)
        assertEquals(2,pocketWalls(listOf(rail(-.26f,-.08f),rail(.08f,.26f))).size)
    }
    @Test fun railStopsInsideMusicBox() {
        val rail=pocketWalls(listOf(MapEdge(Point(-.21f,0f,-3f),Point(-.21f,0f,3f)))).single()
        assertTrue(rail.a.distance()<=.415f && rail.b.distance()<=.415f)
        assertEquals(-.21f,rail.b.x,.002f)
    }
}
