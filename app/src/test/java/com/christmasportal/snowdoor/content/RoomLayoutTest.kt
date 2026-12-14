package com.christmasportal.snowdoor.content

import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class RoomLayoutTest {
    private val tris = listOf(0,1,2, 0,2,3)
    private fun top(label: String,y: Float,x0: Float,x1: Float,z0: Float,z1: Float) =
        Surface(label,label,"HORIZONTAL_UPWARD",listOf(
            Point(x0,y,z0),Point(x1,y,z0),Point(x1,y,z1),Point(x0,y,z1)),tris)
    private val wall = Surface("back","WALL","VERTICAL",listOf(
        Point(-2f,0f,-2f),Point(2f,0f,-2f),Point(2f,2.7f,-2f),Point(-2f,2.7f,-2f)),tris)
    private val floor = top("FLOOR",0f,-2f,2f,-2f,2f)
    private val table = top("TABLE",.74f,-1.5f,-.30f,-1.55f,-.75f)

    @Test fun room() {
        val spots = layout(listOf(table,floor,wall))
        assertEquals(3,spots.size)
        val tree = spots.single { it.kind==Kind.TREE }
        val mini = spots.single { it.kind==Kind.MINI }
        val garland = spots.single { it.kind==Kind.GARLAND }
        assertEquals(.744f,mini.point.y,.001f)
        assertEquals(.004f,tree.point.y,.001f)
        assertTrue(mini.point.distance(tree.point)>.95f)
        assertEquals(-1.97f,garland.point.z,.001f)
        assertEquals(0f,garland.yaw,.001f)
        println("Synthetic room $spots")
    }

    @Test fun rotatedWallFacesOriginRegardlessOfWinding() {
        for (angle in listOf(-2.9f,-1.57f,.3f,1.57f,2.8f)) {
            val rotated = wall.copy(points=wall.points.reversed().map {
                Point(it.x*cos(angle)+it.z*sin(angle),it.y,-it.x*sin(angle)+it.z*cos(angle))
            })
            val p = layout(listOf(rotated)).single()
            assertTrue(cos(p.yaw-angle)>.999f)
            assertEquals(1.97f,p.point.distance(),.001f)
        }
    }

    @Test fun skipInvalidOrExcludedPlanes() {
        val invalid = listOf(wall.copy(type="DOOR"),wall.copy(type="WINDOW"),
            wall.copy(type="VIRTUAL_WALL"),wall.copy(indices=listOf(0,1,55)),
            wall.copy(indices=emptyList()),table.copy(type="BED"),table.copy(orientation="HORIZONTAL_DOWNWARD"),
            top("TABLE",1.95f,-1f,1f,-1f,1f),top("TABLE",.8f,0f,.10f,1f,1.10f))
        assertTrue(layout(invalid).isEmpty())
        assertTrue(layout(emptyList()).isEmpty())
    }

    @Test fun horizontalFallbackNeedsPlausibleHeight() {
        assertTrue(layout(listOf(table.copy(type="UNKNOWN"))).isEmpty())
        assertEquals(Kind.TREE,layout(listOf(floor.copy(type="UNKNOWN"))).single().kind)
        assertTrue(layout(listOf(floor.copy(type="TABLE"))).isEmpty())
    }

    @Test fun duplicateWallIsSuppressed() {
        assertEquals(1,layout(listOf(wall,wall.copy(id="copy"))).size)
    }

    @Test fun triangularTableCannotUseEmptyCorner() {
        val triangle = table.copy(indices=listOf(0,1,2))
        val mini = layout(listOf(triangle)).single()
        val u = (mini.point.x+1.5f)/1.2f
        val v = (mini.point.z+1.55f)/.8f
        assertTrue(u-v>.08f)
    }

    @Test fun thinWallAndPartialFloorSupportRealContactPoints() {
        val strip = wall.copy(points=wall.points.map { it.copy(y=1.55f+.07f*it.y) })
        val patch = top("FLOOR",.02f,-.27f,.27f,-1.88f,-1.4f)
        val spots = layout(listOf(strip,patch))
        assertEquals(setOf(Kind.GARLAND,Kind.TREE),spots.map { it.kind }.toSet())
        assertTrue(spots.single { it.kind==Kind.GARLAND }.scale>1f)
    }

    @Test fun narrowWallHoldsRibbonAndNearFloorStaysClear() {
        val fragment = wall.copy(points=wall.points.map { it.copy(x=.12f*it.x) })
        val near = top("FLOOR",0f,-.4f,.4f,-.45f,.45f)
        assertEquals(Kind.GARLAND,layout(listOf(fragment,near)).single().kind)
    }

    @Test fun growingPlaneDoesNotMoveDecorations() {
        val session = RoomSession()
        val scene = listOf(wall,table,floor)
        assertTrue(session.update(scene,0).isEmpty())
        assertTrue(session.pending)
        val first = session.update(scene,1200)
        assertEquals(3,first.size)
        assertFalse(session.pending)
        for (i in 1..60) {
            val larger = scene.map { s ->
                s.copy(points=s.points.map { it.copy(x=it.x+.02f*i) })
            }
            assertEquals(first,session.update(larger,1200L+600L*i))
            assertFalse(session.pending)
        }
    }

    @Test fun briefLossKeepsLockAndLongLossClearsIt() {
        val session = RoomSession()
        session.update(listOf(wall),0)
        val first = session.update(listOf(wall),1000)
        assertEquals(1,first.size)
        assertEquals(first,session.update(emptyList(),1600))
        assertEquals(first,session.update(listOf(wall),3200))
        assertEquals(first,session.update(emptyList(),4200))
        assertTrue(session.update(emptyList(),9000).isEmpty())
        assertFalse(session.pending)
    }

    @Test fun laterWallAndFloorDoNotDisplaceLockedTable() {
        val session = RoomSession()
        session.update(listOf(table),0)
        val mini = session.update(listOf(table),1100).single()
        session.update(listOf(table,wall,floor),2000)
        val all = session.update(listOf(table,wall,floor),3100)
        assertEquals(3,all.size)
        assertTrue(mini in all)
    }
}
