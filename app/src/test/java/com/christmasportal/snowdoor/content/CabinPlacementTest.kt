package com.christmasportal.snowdoor.content

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class CabinPlacementTest {
    private val eye=Point(0f,1.22f,0f)
    private val w=SnowWindow(Point(0f,1.14f,-1.37f),0f,.55f,.44f,WindowSource.WALL)
    private val empty=WinterPlan(emptyList(),0)
    private val ids=listOf(0,1,2,0,2,3)
    private fun top(l:Float,r:Float,n:Float,f:Float,y:Float=.74f)=Surface("desk","TABLE","HORIZONTAL_UPWARD",
        listOf(Point(l,y,n),Point(r,y,n),Point(r,y,f),Point(l,y,f)),ids)
    private fun box(flat:List<Surface>,window:SnowWindow=w,origin:Point=eye,plan:WinterPlan=empty):Spot =
        layout(flat,window=window,cabin=CabinPlacement(window,origin,plan,flat)).single { it.kind==Kind.MINI }

    private fun supported(flat:List<Surface> = emptyList(),window:SnowWindow=w,origin:Point=eye,plan:WinterPlan=empty):Spot {
        val bed=top(-2f,2f,-2f,2f,.62f).copy(type="BED")
        val q=bedding(listOf(bed),emptyList(),0f)!!
        return box(flat+bed,window,origin,WinterPlan(plan.sheets+q,0))
    }

    @Test fun smallWindowNeverSupportsTheCabin() {
        val c=CabinPlacement(w,eye,empty,emptyList())
        val old=w.front(-.21f*w.width,-.536f*w.height,.15f*w.height+PORTAL_OFFSET+.005f)
        assertFalse(c.fits(old,.27f*w.width))
        assertNull(c.supported())
        val s=supported()
        assertEquals(CabinBase.BED,s.base)
        assertTrue(c.fits(s.point,s.scale))
        assertTrue(s.point.distance(eye) in .55f.. .95f)
        assertEquals(.630f,s.point.y,.001f)
        assertEquals(s,supported())
        assertTrue(s.scale*DISK_SCALE*.452f < cabinRadius(s.scale))
        assertTrue(w.depth(s.point)>cabinRadius(s.scale)+.12f)
    }

    @Test fun boxUsesMeasuredBedAndFacesViewerAcrossBearings() {
        for(i in -12..12) {
            val yaw=i*.26f
            val origin=Point(-.87f,1.24f,.92f)
            val side=w.copy(yaw=yaw,center=Point(origin.x-sin(yaw)*1.2f,1.16f,origin.z-cos(yaw)*1.2f))
            val s=supported(emptyList(),side,origin)
            assertEquals(CabinBase.BED,s.base)
            assertEquals(1f,cos(s.yaw-atan2(origin.x-s.point.x,origin.z-s.point.z)),.0001f)
            for(k in 0..360 step 3) {
                val a=k*PI.toFloat()/180
                val r=s.scale*1.04f
                val edge=Point(s.point.x+r*cos(a),s.point.y,s.point.z+r*sin(a))
                assertTrue(side.depth(edge)>.024f)
            }
        }
    }

    @Test fun realDeskBeatsBedAndFacesDisplacedViewer() {
        val offset=Point(-.86f,1.37f,.12f)
        val s=supported(listOf(top(-1.38f,-.58f,-1.13f,-.29f)),origin=offset)
        assertEquals(CabinBase.TABLE,s.base)
        assertEquals(.741f,s.point.y,.0001f)
        assertEquals(atan2(offset.x-s.point.x,offset.z-s.point.z),s.yaw,.0001f)
    }

    @Test fun shallowShelfOrBedNeverBecomesADesk() {
        val shelf=top(-.35f,.35f,-1.43f,-1.18f)
        assertNull(CabinPlacement(w,eye,empty,listOf(shelf)).supported())
        assertNull(CabinPlacement(w,eye,empty,listOf(shelf.copy(type="BED"))).supported())
    }

    @Test fun useAnotherPartOfTheSameTableWhenItsMiddleWouldBlockTheView() {
        val desk=top(-1.06f,1.06f,-1.34f,-.27f,.91f)
        val s=box(listOf(desk))
        assertEquals(CabinBase.TABLE,s.base)
        assertTrue(abs(s.point.x)>.33f)
        assertTrue(w.depth(s.point)>cabinRadius(s.scale))
    }

    @Test fun screenOnLeftForcesOtherSide() {
        val screen=Surface("pc","SCREEN","VERTICAL",
            listOf(Point(-1f,.52f,-.51f),Point(-.04f,.52f,-.51f),Point(-.04f,1.6f,-.51f),Point(-1f,1.6f,-.51f)),ids)
        val s=supported(listOf(screen))
        assertEquals(CabinBase.BED,s.base)
        assertFalse(w.isLeft(eye,s.point))
    }

    @Test fun clearanceIncludesSideWallsFromMeshAndVeryCloseFrame() {
        val sheet=Sheet(Finish.WALL)
        sheet.positions.addAll(listOf(Point(-.49f,0f,-2f),Point(-.49f,2f,-1f),Point(-.49f,0f,1f)))
        sheet.regions.add(Region(0,3,1f,0f,-.49f))
        val near=w.copy(center=Point(0f,1.16f,-.66f),width=1.32f,height=1.12f)
        val s=supported(emptyList(),near,plan=WinterPlan(listOf(sheet),1))
        assertTrue(s.point.x>0f)
        assertTrue(near.depth(s.point) > cabinRadius(s.scale))
    }

    @Test fun noFreeSpaceDoesNotPutHouseBackOnSill() {
        val obstruction=top(-2f,2f,-2f,2f,1.06f).copy(type="CABINET")
        val c=CabinPlacement(w,eye,empty,listOf(obstruction))
        assertNull(c.supported())
    }
}
