package com.christmasportal.snowdoor.content

import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class NoelRoomTest {
    private val tri=listOf(0,1,2,0,2,3)
    private fun strip(a:Float,b:Float,bottom:Float=0f,top:Float=2.7f,z:Float=-2f)=
        Surface("part$a","WALL","VERTICAL",listOf(Point(a,bottom,z),Point(b,bottom,z),
            Point(b,top,z),Point(a,top,z)),tri)
    private fun base(y:Float)=Surface("deck$y",if(y==0f)"FLOOR" else "CEILING","HORIZONTAL",
        listOf(Point(-2f,y,-1.65f),Point(2f,y,-1.65f),Point(2f,y,1.9f),Point(-2f,y,1.9f)),tri)
    private val pieces=List(10){i->strip(-2f+i*.4f,-2f+(i+1)*.4f,.48f+(i%4)*.11f,2.63f-(i%5)*.084f)}
    private val room=pieces+listOf(base(0f),base(2.7f))
    private fun solve(flat:List<Surface>,windows:Boolean=false)=
        completeShell(flat,emptyList(),winterPlan(flat,emptyList()),windows,defaultHead.aim())
    private val w=SnowWindow(Point(.25f,1.87f,-2.1f),0f,.825f,.66f,WindowSource.WALL)

    @Test fun highWindowKeepsTheLandscapeAtEyeLine(){
        for(eye in listOf(Point(-.19f,1.20f,-.2f),Point(.41f,1.9f,.3f),Point(.33f,1.5f,-1.2f))){
            val f=w.framing(eye)
            val d=2.3f*f.sz
            val p=w.front(d*cos(f.pitch)*sin(f.yaw),-d*sin(f.pitch),
                PORTAL_OFFSET+d*cos(f.pitch)*cos(f.yaw))
            assertEquals(eye.x,p.x,.0002f)
            assertEquals(eye.y,p.y,.0002f)
            assertEquals(eye.z,p.z,.0002f)
        }
    }

    @Test fun raggedBedAndCurtainEdgesBecomeOneContinuousPanel(){
        val room=solve(room)
        val wall=room.plan.sheets.single { it.finish==Finish.WALL }
        assertEquals(2,wall.count)
        assertEquals(1,wall.regions.size)
        assertTrue(wall.positions.minOf { it.y }<=.01f)
        assertTrue(wall.positions.maxOf { it.y }>=2.70f)
        val lid=room.plan.sheets.single { it.finish==Finish.SKY }
        assertTrue(lid.positions.minOf { it.z }<=-2f)
        assertTrue(lid.count<=6)
    }
    @Test fun newBackingNeverBecomesPlacementEvidence(){
        val narrow=List(6){i->strip(-1.2f+i*.4f,-.8f+i*.4f,1.35f,2.01f)}
        val fit=solve(narrow,true).window!!
        val result=solve(narrow+base(0f)+base(2.7f),true)
        assertEquals(.44f,fit.height,.001f)
        assertEquals(fit,result.window)
        val smaller=List(6){i->strip(-1.2f+i*.4f,-.8f+i*.4f,1.35f,1.93f)}
        val limited=solve(smaller+base(0f)+base(2.7f),true)
        assertTrue(limited.plan.areaOf(Finish.WALL)>2f)
        assertNull(limited.window)
    }
    @Test fun isolatedFloorAndDoorSliversAreDiscarded(){
        val sliver=strip(.4f,.54f,0f,.92f,-1f)
        val patch=base(0f).copy(points=base(0f).points.map { Point(it.x*.04f,0f,it.z*.04f-1f) })
        val result=solve(pieces+sliver+patch)
        assertFalse(result.plan.sheets.any { it.finish==Finish.FLOOR })
        assertTrue(result.plan.sheets.single { it.finish==Finish.WALL }.positions.all { abs(it.z+2)<.001f })
    }
    @Test fun ceilingOpeningSurvivesPolygonClipping(){
        val hole=base(2.7f).copy(type="OPENING",points=base(2.7f).points.map { Point(it.x*.22f,it.y,it.z*.24f) })
        val ceiling=solve(room+hole).plan.sheets.single { it.finish==Finish.SKY }
        assertTrue(ceiling.area>6f)
        assertTrue(ceiling.positions.chunked(3).none { t->
            t.minOf { it.x }<0f && t.maxOf { it.x }>0f && t.minOf { it.z }<0f && t.maxOf { it.z }>0f
        })
    }
    @Test fun warmLightIsPartOfWoodAndDoesNotAddAGreyLayer(){
        val wall=solve(room).plan.sheets.single { it.finish==Finish.WALL }
        val backing=Texels(1,1,intArrayOf(0xff524739.toInt()))
        val source=w.copy(center=w.center.copy(z=-2f))
        val atlas=lightSurface(wall,backing,emptyList(),source)!!
        val a=atlas.uv.first();val b=atlas.uv[2];val t=atlas.tile
        val p=wall.positions.first();val q=wall.positions[2]
        fun pixel(x:Float,y:Float):Int {
            val u=a.u+(b.u-a.u)*(x-p.x)/(q.x-p.x)
            val v=a.v+(b.v-a.v)*(y-p.y)/(q.y-p.y)
            return t.pixels[((1-v)*t.height).toInt()*t.width+(u*t.width).toInt()]
        }
        val lit=pixel(.76f,1.58f);val dark=pixel(-1.2f,1.58f)
        assertTrue((lit shr 16 and 255)>(dark shr 16 and 255)+35)
        assertTrue((lit shr 16 and 255)>(lit and 255)+55)
        assertTrue(t.pixels.all { it ushr 24==255 })
        assertTrue(t.width<=1792 && t.height<=1792)
    }
}
