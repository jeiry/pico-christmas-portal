package com.christmasportal.snowdoor.content

import org.junit.Assert.*
import org.junit.Test

class WinterGeometryTest {
    private val wall = Surface("w","WALL","VERTICAL",
        listOf(Point(-1f,0f,-2f),Point(1f,0f,-2f),Point(1f,2f,-2f),Point(-1f,2f,-2f)),
        listOf(0,1,2,0,2,3))
    private val floor = wall.copy(type="FLOOR",points=wall.points.map { Point(it.x,.01f,it.y-2f) })
    private val mesh = ScanBlock(wall.points,wall.indices,List(4){"WALL"})

    @Test fun loadingDependsOnMeasuredCoverage() {
        val plan = winterPlan(listOf(wall,floor),emptyList())
        assertEquals(Readiness.SCAN,plan.readiness(6))
        assertEquals(Readiness.ROOM,plan.readiness(7))
        assertEquals(4,plan.triangles)
        assertEquals(8f,plan.area,.001f)
        val partial = winterPlan(listOf(wall),emptyList())
        assertEquals(Readiness.SCAN,partial.readiness(12))
        assertEquals(Readiness.PARTIAL,partial.readiness(14))
        assertEquals(Readiness.SCAN,winterPlan(emptyList(),emptyList()).readiness(90))
    }

    @Test fun neverBlendTwoCopiesOfOneSurface() {
        val plan = winterPlan(listOf(wall,floor),listOf(mesh))
        assertEquals(1,plan.meshLayers)
        assertEquals(4,plan.triangles)
        assertEquals(2,plan.sheets.size)
        val holey = winterPlan(listOf(wall),listOf(mesh.copy(indices=listOf(0,1,2))))
        assertEquals(0,holey.meshLayers)
        assertEquals(4f,holey.area,.001f)
    }

    @Test fun preserveOpeningsPeopleAndScreens() {
        for (tag in listOf("DOOR","HUMAN","VIRTUAL_WALL","OPENING","WINDOW","SCREEN","STAIRWAY")) {
            val mixed = mesh.copy(labels=listOf(tag,"WALL","WALL","WALL"))
            assertEquals(0,winterPlan(listOf(wall.copy(type=tag)),listOf(mixed)).triangles)
        }
    }

    @Test fun semanticLayersAndUvAreValid() {
        val capture = listOf(wall, floor, floor.copy(type="TABLE"),wall.copy(type="CABINET"),
            floor.copy(type="CEILING",points=floor.points.map { it.copy(y=2.5f) }))
        val plan = winterPlan(capture,emptyList())
        // Lighting modifies the existing surface rather than adding geometry.
        val scanned=setOf(Finish.WALL,Finish.FLOOR,Finish.FABRIC,Finish.WOOD,Finish.SKY)
        assertEquals(scanned,plan.sheets.map { it.finish }.toSet())
        assertEquals(scanned.size,plan.sheets.size)
        for (sheet in plan.sheets) {
            assertEquals(sheet.uv.size,sheet.positions.size)
            assertEquals(0,sheet.positions.size%3)
            assertTrue(sheet.uv.all { it.u.isFinite() && it.v.isFinite() })
            assertTrue(sheet.finish.opacity<1f)
        }
    }

    @Test fun ignoreBadOrNearFaceData() {
        val blocks = listOf(mesh.copy(labels=listOf("WALL")),
            mesh.copy(indices=listOf(0,1,88,0,0,0,0,-1,2)),
            mesh.copy(points=mesh.points.map { it.copy(y=Float.NaN) }),
            mesh.copy(points=mesh.points.map { Point(it.x*.1f,1.3f+it.y*.1f,-.1f) }))
        assertEquals(0,winterPlan(emptyList(),blocks).triangles)
    }

    @Test fun boundTriangleBudget() {
        val crowded = mesh.copy(indices=List(60003){it%3})
        assertEquals(18000,winterPlan(emptyList(),listOf(crowded)).triangles)
    }
}
