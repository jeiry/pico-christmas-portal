package com.christmasportal.snowdoor.content

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class RoomShellTest {
    private fun rect(kind:String,l:Float,r:Float,low:Float=0f,top:Float=2.7f) =
        Surface(kind+l,kind,"VERTICAL",listOf(Point(l,low,-2f),Point(r,low,-2f),
            Point(r,top,-2f),Point(l,top,-2f)),listOf(0,1,2,0,2,3))
    private val wall=rect("WALL",-2f,2f)
    private val window=rect("WINDOW",.3f,1.65f,.95f,2.2f)
    private fun floor(l:Float,r:Float)=rect("FLOOR",l,r,0f,2f).let { s ->
        s.copy(points=s.points.map { Point(it.x,0f,it.y-2.5f) })
    }
    private fun mesh(s:Surface)=ScanBlock(s.points,s.indices,List(4){s.type})
    private fun run(flat:List<Surface>,blocks:List<ScanBlock> = emptyList()) =
        completeShell(flat,blocks,winterPlan(flat,blocks))
    private fun openAt(shell:ShellResult,p:Point)=shell.plan.sheets.filter { it.finish==Finish.WALL }
        .flatMap { it.positions.chunked(3) }.none { tri ->
            p.x in tri.minOf { it.x }..tri.maxOf { it.x } && p.y in tri.minOf { it.y }..tri.maxOf { it.y }
        }

    @Test fun preferMeasuredWindowAndRemoveWallAcrossGlass() {
        val shell=run(listOf(wall,window))
        val w=shell.window!!
        assertEquals(WindowSource.PLANE,w.source)
        assertEquals(.975f,w.center.x,.001f)
        assertTrue(openAt(shell,w.center))
        assertFalse(openAt(shell,Point(-1f,1.6f,-2f)))
        assertTrue(w.overlaps(Spot(Kind.GARLAND,"a",w.center,0f,1f)))
        assertFalse(w.overlaps(Spot(Kind.MINI,"a",w.center,0f,1f)))
        assertFalse(w.overlaps(Spot(Kind.GARLAND,"a",Point(1f,1.5f,2f),0f,1f)))
    }

    @Test fun meshCanSupplyWindowOrWholeWall() {
        val s=run(listOf(wall),listOf(mesh(window)))
        assertEquals(WindowSource.MESH,s.window!!.source)
        assertTrue(openAt(s,s.window.center))
        val f=run(emptyList(),listOf(mesh(wall)))
        assertEquals(WindowSource.WALL,f.window!!.source)
        assertTrue(openAt(f,f.window.center))
        assertTrue(f.window.width>1.4f)
    }

    @Test fun arbitraryWallNormalFacesViewer() {
        val side=wall.copy(points=wall.points.map { Point(2f,it.y,it.x) })
        val w=run(listOf(side)).window!!
        assertEquals(-1f,w.nx,.001f)
        assertTrue(abs(w.nz)<.001f)
        assertEquals(2f,w.depth(Point(0f,0f,0f)),.001f)
    }

    @Test fun leaveDoorScreenAndUnsupportedEdgesOpen() {
        for (label in listOf("DOOR","SCREEN","OPENING","HUMAN","STAIRWAY")) {
            val s=run(listOf(wall,wall.copy(type=label),window))
            assertNull(s.window)
            assertEquals(0f,s.plan.areaOf(Finish.WALL),.001f)
        }
        val masked=run(listOf(wall,rect("DOOR",-.7f,.7f,0f,2.3f)))
        assertTrue(openAt(masked,Point(0f,1.3f,-2f)))
        assertTrue(abs(masked.window!!.center.x)>.7f)
        assertNull(run(listOf(floor(-1f,1f))).window)
        assertNull(run(listOf(rect("WALL",-.2f,.2f))).window)
    }

    @Test fun bridgeSmallGapsOnlyBetweenMeasuredPatches() {
        val a=floor(-2f,0f)
        val b=floor(.24f,1f)
        val s=run(listOf(a),listOf(mesh(b)))
        assertTrue(s.patches>0)
        assertEquals(6f,s.plan.areaOf(Finish.FLOOR),.23f)
        assertEquals(0,run(listOf(a,floor(.65f,1f))).patches)
        assertEquals(0,run(listOf(a,b,floor(.0f,.24f).copy(type="OPENING"))).patches)
        assertEquals(0,run(listOf(a)).patches)
    }

    @Test fun correctedWainscotAndSingleMergedLayer() {
        assertEquals(0f,shellUV(Finish.WALL,1f,0f).v,.001f)
        val s=run(listOf(wall),listOf(mesh(wall))).plan
        assertEquals(1,s.sheets.size)
        assertTrue(s.areaOf(Finish.WALL) in 8f..10f)
        assertTrue(s.triangles<16)
    }

    @Test fun curtainOpensOnlyAtTheGlassAndWreathFindsSpareWall() {
        val curtain=wall.copy(type="CURTAIN",points=wall.points.map { it.copy(z=-1.91f) })
        val flat=listOf(wall,window,curtain)
        val s=run(flat)
        val w=s.window!!
        val fabric=s.plan.sheets.single { it.finish==Finish.FABRIC }
        assertEquals(10.8f-w.width*w.height,fabric.area,.001f)
        assertEquals(fabric.positions.size,fabric.uv.size)
        val wreath=layout(flat,window=w).single { it.kind==Kind.GARLAND }
        assertFalse(w.overlaps(wreath))
        assertTrue(wreath.point.x<0f)
    }

    @Test fun missingPortalAssetsKeepFallbackWallIntact() {
        val flat=listOf(wall)
        val s=completeShell(flat,emptyList(),winterPlan(flat,emptyList()),false)
        assertNull(s.window)
        assertFalse(openAt(s,Point(0f,1.5f,-2f)))
    }
}
