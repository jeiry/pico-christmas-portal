package com.christmasportal.snowdoor.content

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

internal enum class Finish(val texture: String, val opacity: Float) {
    WALL("wall",.94f), FLOOR("oak",.79f), FABRIC("tartan",.54f),
    QUILT("tartan",.84f), WOOD("oak",.68f), SKY("night",.92f)
}

internal data class ScanBlock(val points: List<Point>, val indices: List<Int>, val labels: List<String>)
internal data class TileUV(val u: Float, val v: Float)
internal data class Region(val first:Int,val end:Int,val nx:Float,val nz:Float,val d:Float,val floor:Float?=null)
internal class Sheet(val finish: Finish) {
    val regions=mutableListOf<Region>()
    val positions = ArrayList<Point>()
    val uv = ArrayList<TileUV>()
    var bedding:String?=null
    var quiltMap:SupportMap?=null
    var seamCells=0
    val curtains = java.util.BitSet()
    var area = 0f
    val count get() = positions.size / 3
}

internal data class WinterPlan(val sheets: List<Sheet>, val meshLayers: Int,
    val scannedSheets: List<Sheet> = emptyList()) {
    val triangles = sheets.sumOf { it.count }
    val area = sheets.sumOf { it.area.toDouble() }.toFloat()
    fun areaOf(kind: Finish) = sheets.firstOrNull { it.finish==kind }?.area ?: 0f
    fun guide() = when {
        areaOf(Finish.WALL)<.65f -> Guide.WALL
        areaOf(Finish.FLOOR)<.35f -> Guide.FLOOR
        else -> Guide.JOINING
    }
    fun readiness(seconds: Int): Readiness {
        val wall = areaOf(Finish.WALL)
        val floor = areaOf(Finish.FLOOR)
        return when {
            wall>=.65f && floor>=.35f && area>=2.0f &&
                (seconds>=7 || seconds>=3 && scannedSheets.any { it.finish==Finish.WALL && it.area>=.65f }) -> Readiness.ROOM
            seconds>=14 && (wall>=.65f || floor>=.65f) && area>=1f -> Readiness.PARTIAL
            else -> Readiness.SCAN
        }
    }
}
internal enum class Guide { LOADING, SCAN, WALL, FLOOR, JOINING, READY }
internal enum class Readiness { SCAN, PARTIAL, ROOM }

// No bounding boxes or invented wall extensions. Each output triangle came from the headset.
private class PaintBatch {
    val layers = mutableMapOf<Finish,Sheet>()
    private var total = 0
    fun add(points: List<Point>, ids: List<Int>, uniform: String?, labels: List<String>) {
        if (uniform==null && labels.isNotEmpty() && labels.size!=points.size) return
        for (i in 0 until ids.size-2 step 3) {
            if (total>=56000) return
            val ai = ids[i]; val bi = ids[i+1]; val ci = ids[i+2]
            val a = points.getOrNull(ai) ?: continue
            val b = points.getOrNull(bi) ?: continue
            val c = points.getOrNull(ci) ?: continue
            if (!eligible(a) || !eligible(b) || !eligible(c)) continue
            val label = uniform ?: if (labels.isEmpty()) "UNKNOWN" else {
                val l = labels[ai]; val m = labels[bi]; val n = labels[ci]
                if (excluded(l) || excluded(m) || excluded(n)) continue
                if (l==m || l==n) l else if (m==n) m else continue
            }
            val x1 = b.x-a.x; val y1 = b.y-a.y; val z1 = b.z-a.z
            val x2 = c.x-a.x; val y2 = c.y-a.y; val z2 = c.z-a.z
            val nx = y1*z2-z1*y2; val ny = z1*x2-x1*z2; val nz = x1*y2-y1*x2
            val norm = sqrt(nx*nx+ny*ny+nz*nz)
            if (!norm.isFinite() || norm<.000001f) continue
            val h = (a.y+b.y+c.y)/3
            val flat = abs(ny)>.76f*norm
            val finish = when (label) {
                "WALL","COLUMN","BEAM" -> Finish.WALL
                "FLOOR" -> Finish.FLOOR
                "CEILING" -> Finish.SKY
                "TABLE","BED","SOFA","CHAIR","CURTAIN" -> Finish.FABRIC
                "CABINET" -> Finish.WOOD
                "UNKNOWN" -> when {
                    flat && abs(h)<.16f -> Finish.FLOOR
                    flat && h>2.20f -> Finish.SKY
                    // Unknown vertical furniture, windows and screens stay in passthrough.
                    else -> continue
                }
                else -> continue
            }
            if (finish==Finish.WALL && flat || finish==Finish.FLOOR && !flat) continue
            val sheet = layers.getOrPut(finish) { Sheet(finish) }
            if (sheet.count>=18000) continue // Three vertices per triangle, below 16-bit limit.
            fun emit(p: Point) {
                val across = if (abs(nz)>=abs(nx)) p.x else p.z
                val uv = when (finish) {
                    Finish.WALL -> TileUV(across/1.5f,p.y/3f)
                    Finish.FLOOR -> TileUV(p.x/1.6f,p.z/1.6f)
                    Finish.SKY -> TileUV(p.x/2.4f,p.z/2.4f)
                    else -> {
                        val repeat = if (finish==Finish.FABRIC) 1.04f else 1.45f
                        if (flat) TileUV(p.x/repeat,p.z/repeat) else TileUV(across/repeat,-p.y/repeat)
                    }
                }
                sheet.positions.add(p)
                sheet.uv.add(uv)
            }
            if (label=="CURTAIN") sheet.curtains.set(sheet.count)
            emit(a); emit(b); emit(c)
            sheet.area += .5f*norm
            total++
        }
    }

    private fun eligible(p: Point) = p.y in -.5f..5f && hypot(p.x,p.z)<=8f &&
        (hypot(p.x,p.z)>.35f || p.y<.4f || p.y>2.1f)
    private fun excluded(label: String) = when(label) {
        "HUMAN","SCREEN","WINDOW","DOOR","OPENING","VIRTUAL_WALL","STAIRWAY" -> true
        else -> false
    }
}

internal fun winterPlan(planes: List<Surface>, blocks: List<ScanBlock>): WinterPlan {
    val flat = PaintBatch()
    for (s in planes) flat.add(s.points,s.indices,s.type,emptyList())
    val scanned = PaintBatch()
    for (m in blocks) scanned.add(m.points,m.indices,null,m.labels)
    // Prefer detailed geometry if coverage is comparable. Never draw two skins over the same layer.
    var used = 0
    val sheets = Finish.entries.mapNotNull { kind ->
        val plane = flat.layers[kind]
        val mesh = scanned.layers[kind]
        val best = if (mesh!=null && (plane==null || mesh.area >= .8f*plane.area)) {
            used++; mesh
        } else plane
        best?.takeIf { it.area>=.015f }
    }
    return WinterPlan(sheets,used,scanned.layers.values.toList())
}
