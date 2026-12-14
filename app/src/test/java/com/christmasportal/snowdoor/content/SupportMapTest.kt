package com.christmasportal.snowdoor.content

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class SupportMapTest {
    private val ids=listOf(0,1,2,0,2,3)
    private val eye=Point(0f,1.26f,0f)
    private val window=SnowWindow(Point(0f,1.18f,-1.55f),0f,.55f,.44f,WindowSource.WALL)
    private fun top(kind:String,l:Float,r:Float,y:Float=.58f,a:Float=-1.40f,b:Float=-.32f)=
        Surface(kind+l,kind,"HORIZONTAL_UPWARD",listOf(Point(l,y,a),Point(r,y,a),Point(r,y,b),Point(l,y,b)),ids)
    private fun mesh(s:Surface)=ScanBlock(s.points,ids,List(4){s.type})
    private fun painted(q:Sheet,x:Float,z:Float)=q.positions.chunked(3).any { tri->
        x in tri.minOf { it.x }..tri.maxOf { it.x } && z in tri.minOf { it.z }..tri.maxOf { it.z }
    }

    @Test fun adjacentBedAnchorsAndMeshShareOneContinuousQuilt(){
        val pieces=listOf(top("BED",-.98f,-.47f),top("BED",-.38f,.05f))
        val blocks=listOf(mesh(top("BED",.13f,.95f,.596f)))
        val q=bedding(pieces,blocks,0f)!!
        assertEquals("MERGED",q.bedding)
        assertTrue(q.seamCells>0)
        assertTrue(q.area in 1.95f..2.2f)
        for(i in -18..18)assertTrue(painted(q,i*.05f,-.72f))
        assertEquals(1,q.regions.size)
        val s=CabinPlacement(window,eye,WinterPlan(listOf(q),1),pieces,blocks).supported()!!
        assertEquals(CabinBase.BED,s.base)
        assertEquals(q.positions.first().y+.001f,s.point.y,.0001f)
        assertTrue(painted(q,s.point.x,s.point.z))
    }

    @Test fun crossingSeamsCloseWithoutEmbroideringHolesOrHighScreenShadows(){
        val flat=buildList {
            for(i in 0..2)add(top("BED",-.28f+.69f*i,.32f+.69f*i,.25f,-2.06f,-1.35f))
            add(top("SCREEN",.36f,1.72f,.84f,-1.76f,-1.74f))
        }
        val blocks=List(5){i->mesh(top("BED",-.28f+.41f*i,.08f+.41f*i,.247f,-1.27f,-.57f))}
        val q=bedding(flat,blocks,-.31f)!!
        for(i in 0..38)for(j in 0..27){
            val x= -.24f+.05f*i;val z= -2.02f+.05f*j
            assertTrue("gap at $x $z",painted(q,x,z))
        }
        assertTrue(q.count<12)
        val masked=bedding(flat+top("HUMAN",.32f,.42f,.32f,-1.37f,-1.26f),blocks,-.31f)!!
        assertFalse(painted(masked,.37f,-1.31f))
    }

    @Test fun sewnAreaDoesNotSupportTheBase(){
        val strips=(0..5).map { i->top("BED",-.52f+i*.2f,-.42f+i*.2f) }
        val q=bedding(strips,emptyList(),0f)!!
        assertTrue(q.seamCells>0)
        assertNull(CabinPlacement(window,eye,WinterPlan(listOf(q),0),strips).supported())
    }

    @Test fun noFillThroughHumanOrDesk(){
        for(kind in listOf("HUMAN","TABLE","CABINET","SCREEN","OPENING")){
            val flat=listOf(top("BED",-1f,-.09f),top("BED",.09f,1f),top(kind,-.10f,.10f,.68f))
            val q=bedding(flat,emptyList(),0f)!!
            assertFalse(painted(q,0f,-.74f))
            assertTrue(painted(q,.61f,-.74f))
            assertTrue(painted(q,-.61f,-.74f))
        }
    }

    @Test fun separateBedsAndDifferentLevelsNeverFormABridge(){
        for(r in listOf(top("BED",.48f,.98f),top("BED",.07f,.98f,.80f))){
            val q=bedding(listOf(top("BED",-.98f,-.06f),r),emptyList(),0f)!!
            assertFalse(painted(q,0f,-.71f))
        }
    }

    @Test fun meshOnlyTableBeatsFloorEvenWithoutPlaneLabel(){
        val block=mesh(top("TABLE",-.94f,.94f,.76f))
        val floor=top("FLOOR",-1.5f,1.5f,0f)
        val plan=completeShell(listOf(floor),listOf(block),winterPlan(listOf(floor),listOf(block)),false).plan
        val mini=CabinPlacement(window,eye,plan,listOf(floor),listOf(block)).supported()!!
        assertEquals(CabinBase.TABLE,mini.base)
        assertEquals(.761f,mini.point.y,.0001f)
        val ground=CabinPlacement(window,eye,plan,listOf(floor)).supported()!!
        assertEquals(CabinBase.FLOOR,ground.base)
        assertEquals(.001f,ground.point.y,.0001f)
        assertNull(CabinPlacement(window,eye,plan,emptyList()).supported())
    }

    @Test fun noChairOrSlopingTable(){
        val angled=top("TABLE",-.7f,.7f).let { s->s.copy(points=s.points.map { it.copy(y=it.y+.21f*it.x) }) }
        val c=CabinPlacement(window,eye,WinterPlan(emptyList(),0),listOf(angled,top("CHAIR",-.91f,.91f)))
        assertNull(c.supported())
    }

    @Test fun perpendicularScreenProtectsItsOwnFaceWithoutCuttingASlitInTheSideWall(){
        val wall=Surface("w","WALL","VERTICAL",listOf(Point(-2f,0f,-2f),Point(2f,0f,-2f),
            Point(2f,2.6f,-2f),Point(-2f,2.6f,-2f)),ids)
        val side=wall.copy(id="s",points=wall.points.map { Point(2f,it.y,it.x) })
        val panel=wall.copy(type="SCREEN",id="pc",points=wall.points.map {
            Point(if(it.x<0).40f else 1.84f,.65f+.50f*it.y,-1.82f)
        })
        val flat=listOf(wall,side,panel)
        val q=completeShell(flat,emptyList(),winterPlan(flat,emptyList()),false).plan.sheets.single { it.finish==Finish.WALL }
        assertFalse(q.positions.chunked(3).any { tri->tri.all { abs(it.z+2f)<.001f } &&
            1.1f in tri.minOf { it.x }..tri.maxOf { it.x } && 1.28f in tri.minOf { it.y }..tri.maxOf { it.y } })
        assertTrue(q.positions.chunked(3).any { tri->tri.all { abs(it.x-2f)<.001f } &&
            -1.82f in tri.minOf { it.z }..tri.maxOf { it.z } && 1.28f in tri.minOf { it.y }..tri.maxOf { it.y } })
    }

    @Test fun closeMeasuredFloorAtWallButKeepOpeningClear(){
        val wall=Surface("w","WALL","VERTICAL",listOf(Point(-2f,0f,-2f),Point(2f,0f,-2f),
            Point(2f,2.6f,-2f),Point(-2f,2.6f,-2f)),ids)
        val door=wall.copy(id="door",type="DOOR",points=wall.points.map { it.copy(x=it.x*.23f) })
        val flat=listOf(wall,door,top("FLOOR",-2f,2f,0f,-1.69f,1.78f))
        val shell=completeShell(flat,emptyList(),winterPlan(flat,emptyList()),false)
        val floor=shell.plan.sheets.first { it.finish==Finish.FLOOR }
        assertTrue(painted(floor,.91f,-1.91f))
        assertFalse(painted(floor,0f,-1.91f))
    }
}
