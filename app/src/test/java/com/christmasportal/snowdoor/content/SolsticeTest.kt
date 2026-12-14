package com.christmasportal.snowdoor.content

import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

class SolsticeTest {
    private val back=Surface("back","WALL","VERTICAL",
        listOf(Point(-2f,0f,-2f),Point(1.78f,0f,-2f),Point(1.78f,2.35f,-2f),Point(-2f,2.35f,-2f)),
        listOf(0,1,2,0,2,3))
    private val side=back.copy(id="side",points=back.points.map { Point(2f,it.y,-it.x) })
    private val floor=back.copy(id="base",type="FLOOR",points=back.points.map { Point(it.x,0f,it.y-1.54f) })
    private val lid=floor.copy(id="lid",type="CEILING",points=floor.points.map { it.copy(y=2.66f) })
    private val room=listOf(back,side,floor,lid)
    private val mesh=ScanBlock(back.points,back.indices,List(4){"WALL"})
    private fun solve(flat:List<Surface>,blocks:List<ScanBlock> = emptyList(),allow:Boolean=false)=
        completeShell(flat,blocks,winterPlan(flat,blocks),allow,defaultHead.aim())
    private fun covers(s:Sheet,p:Point)=s.positions.chunked(3).any { t ->
        p.x in t.minOf { it.x }..t.maxOf { it.x } && p.y in t.minOf { it.y }..t.maxOf { it.y } &&
        p.z in t.minOf { it.z }..t.maxOf { it.z }
    }

    @Test fun noRealWindowDelayOnceCoverageIsReliable(){
        assertEquals(Guide.WALL,winterPlan(listOf(floor),emptyList()).guide())
        assertEquals(Guide.FLOOR,winterPlan(listOf(back),emptyList()).guide())
        val full=winterPlan(room,listOf(mesh))
        assertEquals(Guide.JOINING,full.guide())
        assertEquals(Readiness.SCAN,full.readiness(2))
        assertEquals(Readiness.ROOM,full.readiness(3))
        assertEquals(Readiness.ROOM,winterPlan(room,emptyList()).readiness(7))
        assertEquals(Readiness.SCAN,winterPlan(emptyList(),listOf(mesh)).readiness(4))
    }
    @Test fun measuredCornersAndTopJoinWithoutExtendingTheUsableWall(){
        val full=solve(room)
        val walls=full.plan.sheets.single { it.finish==Finish.WALL }
        val ceiling=full.plan.sheets.single { it.finish==Finish.SKY }
        assertTrue(covers(walls,Point(1.94f,2.55f,-2f)))
        assertTrue(covers(walls,Point(2f,1.6f,-1.94f)))
        assertTrue(covers(ceiling,Point(.7f,ceiling.positions[0].y,-1.92f)))
        assertFalse(covers(ceiling,Point(0f,ceiling.positions[0].y,-2.6f)))
        val w=solve(room,allow=true).window!!
        assertTrue(w.center.x+FRAME*w.width<=1.78f)
        assertTrue(w.center.y+FRAME*w.height<=2.35f)
    }
    @Test fun protectedOpeningSurvivesCornerRepair(){
        val door=back.copy(type="DOOR",points=back.points.map { it.copy(x=if(it.x<0)1.68f else 2f) })
        val walls=solve(room+door).plan.sheets.single { it.finish==Finish.WALL }
        assertFalse(covers(walls,Point(1.93f,1.2f,-2f)))
    }
    @Test fun mixedFurnitureFragmentsAreNotDrapedOverTheRoom(){
        val block=mesh.copy(labels=listOf("TABLE","CHAIR","TABLE","TABLE"))
        val painted=solve(room,listOf(block)).plan
        assertEquals(0f,painted.areaOf(Finish.FABRIC),0f)
        val desk=floor.copy(type="TABLE",points=floor.points.map { it.copy(y=.76f) })
        assertTrue(solve(room+desk,listOf(block)).plan.areaOf(Finish.FABRIC)>1f)
    }
    @Test fun bouncedLightOnlyTouchesMeasuredSurfaces(){
        val captured=solve(room,allow=true)
        val w=captured.window!!
        val spot=Spot(Kind.GARLAND,"w",Point(-1.1f,1.8f,-1.97f),0f,.52f)
        val plain=Texels(2,2,IntArray(4){0xff605044.toInt()})
        val plan=captured.plan
        val before=plan.sheets.map { it.positions.toList() }
        for(s in plan.sheets){
            val glow=lightSurface(s,plain,listOf(spot),w)!!
            assertTrue(glow.uv.all { it.u in 0f..1f && it.v in 0f..1f })
            assertEquals(s.positions.size,glow.uv.size)
            assertTrue(glow.tile.pixels.any { it ushr 24==255 })
        }
        assertEquals(before,plan.sheets.map { it.positions })
        assertTrue(plan.sheets.single { it.finish==Finish.WALL }.positions.none {
            abs(w.across(it))<w.width*.44f && abs(it.y-w.center.y)<w.height*.44f })
    }
}
