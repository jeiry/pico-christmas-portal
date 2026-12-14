package com.christmasportal.snowdoor.content

import org.junit.Assert.*
import org.junit.Test

class BeddingTest {
    private val idx=listOf(0,1,2,0,2,3)
    private fun top(name:String,height:Float=.24f,size:Float=1f)=Surface(name,name,"HORIZONTAL",
        listOf(Point(-.86f*size,height,-1.95f*size),Point(.86f*size,height,-1.95f*size),
            Point(.86f*size,height,-.15f*size),Point(-.86f*size,height,-.15f*size)),idx)
    private val ground=top("FLOOR",-.32f,1.6f)
    private val sheet=top("BED")
    private val patch=ScanBlock(sheet.points,idx,List(4){"BED"})
    @Test fun quiltNeverUsesUnmeasuredCorners(){
        val q=bedding(listOf(sheet.copy(indices=idx.take(3))),emptyList(),-.32f)!!
        assertEquals(1,q.count)
        assertEquals("PLANE",q.bedding)
        assertTrue(q.positions.none { it.x<0 && it.z>-.2f })
        val m=bedding(listOf(sheet),listOf(patch),-.32f)!!
        assertEquals("MESH",m.bedding)
        assertEquals(2,m.count)
    }
    @Test fun partialScanCanUseTaggedBedBelowStageOrigin(){
        val patch=top("BED",-.09f,.23f)
        val halves=listOf(patch.copy(indices=idx.take(3)),patch.copy(indices=idx.drop(3)))
        assertEquals(2,bedding(halves,emptyList(),null)!!.count)
        assertNull(bedding(listOf(patch.copy(type="UNKNOWN")),emptyList(),null))
        assertNull(bedding(halves,emptyList(),0f))
    }
    @Test fun lowWideUntaggedSurfaceNeedsFloorSupport(){
        val low=top("UNKNOWN")
        assertEquals("LOW_PLANE",bedding(listOf(low),emptyList(),-.32f)!!.bedding)
        assertEquals("LOW_MESH",bedding(emptyList(),listOf(patch.copy(labels=emptyList())),-.32f)!!.bedding)
        assertNull(bedding(listOf(low),emptyList(),null))
        assertNull(bedding(listOf(top("UNKNOWN",.54f)),emptyList(),-.32f))
        assertNull(bedding(listOf(top("UNKNOWN",.21f,.39f)),emptyList(),-.32f))
        assertNull(bedding(listOf(top("TABLE")),listOf(patch.copy(labels=emptyList())),-.32f))
    }
    @Test fun neverDrapeOverProtectedRealObjects(){
        for(s in listOf("HUMAN","SCREEN","WALL","TABLE","CHAIR","DOOR","WINDOW")){
            assertNull(bedding(emptyList(),listOf(patch.copy(labels=listOf(s,"BED","BED","BED"))),-.32f))
        }
        val headboard=sheet.copy(points=sheet.points.map { Point(it.x,-it.z*.4f,-1.8f) })
        assertNull(bedding(listOf(headboard),emptyList(),-.32f))
    }
    @Test fun crownNeverRepeatsBelowSkirtingAtNegativeFloor(){
        val wall=Surface("w","WALL","VERTICAL",listOf(Point(-2f,-.34f,-2f),Point(2f,-.34f,-2f),
            Point(2f,2.98f,-2f),Point(-2f,2.98f,-2f)),idx)
        val planes=listOf(wall,ground,sheet)
        val room=completeShell(planes,emptyList(),winterPlan(planes,emptyList()),false).plan
        assertTrue(room.areaOf(Finish.QUILT)>2f)
        val mesh=room.sheets.single { it.finish==Finish.WALL }
        assertEquals(-.32f,mesh.positions.minOf { it.y },.001f)
        val tile=Texels(1,20,IntArray(20){if(it<4)0xff0000 else 0xff})
        val t=lightSurface(mesh,tile,emptyList(),null)!!.tile
        val samples=(5 until t.height-5).map { t.pixels[it*t.width+t.width/2] }
        val top=samples.map { (it shr 16 and 255)>(it and 255) }
        assertTrue(top.first())
        assertFalse(top.last())
        assertEquals(1,top.zipWithNext().count { it.first!=it.second })
    }
}
