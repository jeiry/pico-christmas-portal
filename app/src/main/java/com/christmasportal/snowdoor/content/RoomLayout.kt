package com.christmasportal.snowdoor.content

import kotlin.math.*

internal data class Point(val x: Float, val y: Float, val z: Float) {
    fun distance(other: Point = Point(0f, 0f, 0f)) = hypot(x - other.x, z - other.z)
}
internal data class Surface(
    val id: String, val type: String, val orientation: String,
    val points: List<Point>, val indices: List<Int>
) {
    val valid get() = points.size >= 3 && indices.size >= 3 && indices.all { it in points.indices } &&
        points.all { it.x.isFinite() && it.y.isFinite() && it.z.isFinite() }
}
internal enum class Kind { GARLAND, TREE, MINI }
internal enum class CabinBase { TABLE, BED, FLOOR }
internal data class Spot(
    val kind: Kind, val id: String, val point: Point, val yaw: Float, val scale: Float,
    val base: CabinBase? = if(kind==Kind.MINI) CabinBase.TABLE else null
)

private data class UV(val u: Float, val v: Float)
private fun side(p: UV, a: UV, b: UV) = (p.u-b.u)*(a.v-b.v) - (a.u-b.u)*(p.v-b.v)
private class Patch(surface: Surface, project: (Point) -> UV) {
    private val p = surface.points.map(project)
    private val indices = surface.indices
    val left = p.minOf { it.u }
    val right = p.maxOf { it.u }
    val low = p.minOf { it.v }
    val high = p.maxOf { it.v }
    fun contains(u: Float, v: Float): Boolean {
        val q = UV(u, v)
        for (i in 0 until indices.size-2 step 3) {
            val a = p[indices[i]]
            val b = p[indices[i+1]]
            val c = p[indices[i+2]]
            if (abs(side(a,b,c)) < 1e-8f) continue
            val s = side(q,a,b)
            val t = side(q,b,c)
            val w = side(q,c,a)
            if (minOf(s,t,w) >= -1e-6f || maxOf(s,t,w) <= 1e-6f) return true
        }
        return false
    }
}

// Keep diagnostics categorical. Never log a room outline, an anchor ID or a pose.
internal class LayoutStats {
    private val reasons = sortedMapOf<String,Int>()
    fun reject(reason: String): Spot? {
        reasons[reason] = (reasons[reason] ?: 0) + 1
        return null
    }
    override fun toString() = reasons.toString()
}

private fun Surface.wall(stats: LayoutStats, window: SnowWindow?): Spot? {
    val a = points.maxBy { it.distance(points.first()) }
    val b = points.maxBy { it.distance(a) }
    val span = a.distance(b)
    if (span < .32f) return stats.reject("wallNarrow")
    val dx = (b.x-a.x)/span
    val dz = (b.z-a.z)/span
    val sign = if (a.x*dz-a.z*dx > 0f) -1f else 1f
    val nx = dz*sign
    val nz = -dx*sign
    if (abs(nx*a.x+nz*a.z) < .24f) return stats.reject("wallNear")
    if (points.any { abs((it.x-a.x)*nx+(it.z-a.z)*nz) > .18f })
        return stats.reject("wallTilt")
    val patch = Patch(this) { UV((it.x-a.x)*dx+(it.z-a.z)*dz, it.y) }
    // A wreath hangs by its centre. Its bow and dangling stars need no backing mesh.
    // Also require both ends of the lights to land on this same patch.
    val minY = max(.85f,patch.low+.02f)
    val maxY = min(2.42f,patch.high-.02f)
    if (minY > maxY) return stats.reject("wallHeight")
    val wanted = minOf(1.30f,span/2.42f)
    for (s in listOf(wanted,.83f*wanted,.60f*wanted,.4f*wanted,.28f)) {
        if (s < .27f || s>wanted) continue
        for (mid in listOf(.50f,.35f,.65f,.20f,.80f)) {
            val u = mid*span
            for (y in listOf(1.68f.coerceIn(minY,maxY),(minY+maxY)/2,maxY,minY,
                .75f*maxY+.25f*minY,.75f*minY+.25f*maxY)) {
                if ((-2..2).all { patch.contains(u+it*.55f*s,y) }) {
                    val pos = Point(a.x+u*dx+.03f*nx,y,a.z+u*dz+.03f*nz)
                    val spot=Spot(Kind.GARLAND,id,pos,atan2(nx,nz),s)
                    if(window?.overlaps(spot)!=true) return spot
                }
            }
        }
    }
    // A fragmented semantic wall may expose only a narrow vertical strip.
    // Attach the ribbon to three measured points on that strip.
    if (type=="WALL") {
        for (i in listOf(4,3,5,2,6,1,7)) for (j in listOf(4,5,3,6,2,7,1)) {
            val u = i*span/8
            val y = minY+(maxY-minY)*j/8
            if (patch.contains(u,y) && patch.contains(u-.09f,y) && patch.contains(u+.09f,y)) {
                val pos = Point(a.x+u*dx+.03f*nx,y,a.z+u*dz+.03f*nz)
                val spot=Spot(Kind.GARLAND,id,pos,atan2(nx,nz),min(.56f,max(.32f,wanted)))
                if(window?.overlaps(spot)!=true) return spot
            }
        }
    }
    return stats.reject("wallSupport")
}

private fun Surface.horizontal(floor: Boolean, avoid: Spot?, stats: LayoutStats): Spot? {
    val patch = Patch(this) { UV(it.x,it.z) }
    val y = points.map { it.y }.average().toFloat()
    val what = if (floor) "floor" else "table"
    if (points.any { abs(it.y-y) > .10f }) return stats.reject(what+"Tilt")
    if (floor && abs(y) > (if (type=="FLOOR") .45f else .20f) || !floor && y !in .42f..1.25f)
        return stats.reject(what+"Height")
    val xs = patch.right-patch.left
    val zs = patch.high-patch.low
    val steps = if (floor) 12 else 6
    for (scale in if (floor) listOf(1.02f,.81f,.60f) else listOf(.36f,.26f,.18f)) {
        // Only the pot and presents contact the floor. A table must support the full village.
        val radius = (if (floor) .14f else .47f)*scale
        if (min(xs,zs) < radius*2) continue
        var best: Spot? = null
        var score = Float.MAX_VALUE
        for (i in 1 until steps) for (j in 1 until steps) {
            val x = patch.left+xs*i/steps
            val z = patch.low+zs*j/steps
            val p = Point(x,y+.004f,z)
            val d = p.distance()
            if (d < (if (floor) .49f+.42f*scale else .42f) || d > 5f) continue
            if (avoid != null && p.distance(avoid.point) < .40f*scale+max(.28f,cabinRadius(avoid.scale))) continue
            val rank = if (floor) abs(d-1.85f) + .55f*z/d + .5f*abs(abs(x)-.95f)
                else abs(d-.95f) + .35f*z/d + .15f*(abs(i-3)+abs(j-3))
            if (rank >= score || !patch.contains(x,z)) continue
            if ((0..7).any { k ->
                val a = k*PI/4
                !patch.contains(x+radius*cos(a).toFloat(),z+radius*sin(a).toFloat())
            }) continue
            val yaw = atan2(-x,-z)
            if (floor && (-1..1).any { k ->
                val u = .23f*k*scale
                val v = (if (k==0) .345f else .26f)*scale
                !patch.contains(x+cos(yaw)*u+sin(yaw)*v,z-sin(yaw)*u+cos(yaw)*v)
            }) continue
            score = rank
            best = Spot(if (floor) Kind.TREE else Kind.MINI,id,p,yaw,scale)
        }
        if (best != null) return best
    }
    return stats.reject(what+"Support")
}

private fun Spot.overlaps(other: Spot) = kind==Kind.GARLAND && other.kind==Kind.GARLAND &&
    point.distance(other.point)<1.19f*(scale+other.scale) && cos(yaw-other.yaw)>.8f

internal fun layout(surfaces: Collection<Surface>, previous: List<Spot> = emptyList(),
                    stats: LayoutStats = LayoutStats(), window: SnowWindow? = null,
                    cabin: CabinPlacement? = null): List<Spot> {
    val valid = surfaces.filter { surface -> surface.valid.also { if (!it) stats.reject("mesh") } }
    val result = mutableListOf<Spot>()
    fun priority(spot: Spot) = spot.scale - spot.point.distance()*.035f
    val upward = valid.filter { it.orientation=="HORIZONTAL_UPWARD" ||
        (it.type in listOf("TABLE","FLOOR") && it.orientation=="UNKNOWN_ORIENTATION") }
    fun bestMini(label: String) = upward.filter { it.type == label }
        .mapNotNull { it.horizontal(false,null,stats) }.maxByOrNull(::priority)
    val oldTree = previous.find { it.kind==Kind.TREE }
    val mini = if(cabin!=null)cabin.supported() else previous.find { it.kind==Kind.MINI } ?: bestMini("TABLE")?.takeIf {
        oldTree==null || oldTree.point.distance(it.point) >= .40f*oldTree.scale+.28f
    }
    if (mini != null) result.add(mini)
    // Never mistake an unknown surface at desk height for a table.
    val floor = oldTree ?: upward.filter {
        it.type=="FLOOR" || it.type=="UNKNOWN" && abs(it.points.first().y)<.20f
    }.mapNotNull { it.horizontal(true,mini,stats) }.maxByOrNull(::priority)
    if (floor != null) result.add(floor)
    result.addAll(previous.filter { it.kind==Kind.GARLAND })
    val walls = valid.filter {
        (it.type=="WALL" || it.type=="UNKNOWN" && it.orientation=="VERTICAL") &&
            previous.none { spot -> spot.id==it.id }
    }.mapNotNull { it.wall(stats,window) }.sortedByDescending(::priority)
    for (w in walls) {
        if (result.count { it.kind == Kind.GARLAND } >= 4) break
        if (result.none { it.overlaps(w) }) result.add(w)
    }
    return result
}

// This lock lives for one resumed Stage only. Do not chase a scanning polygon's changing centroid.
internal class RoomSession {
    private var fixed = emptyList<Spot>()
    private val missingSince = mutableMapOf<String,Long>()
    private val firstSeen = mutableMapOf<String,Long>()

    val pending get() = missingSince.isNotEmpty() || firstSeen.isNotEmpty()

    fun update(surfaces: List<Surface>, now: Long, stats: LayoutStats = LayoutStats()): List<Spot> {
        val byId = surfaces.associateBy { it.id }
        val kept = fixed.filter { spot ->
            val surface = byId[spot.id]
            val active = surface!=null && (surface.type=="UNKNOWN" || surface.type==when(spot.kind) {
                Kind.MINI -> "TABLE"
                Kind.TREE -> "FLOOR"
                Kind.GARLAND -> "WALL"
            })
            if (active) missingSince.remove(spot.id)
            active || now-missingSince.getOrPut(spot.id) { now } < 4200
        }
        val candidates = layout(surfaces,kept,stats)
        firstSeen.keys.retainAll(candidates.map { it.id }.toSet())
        fixed = candidates.filter { spot ->
            spot in kept || now-firstSeen.getOrPut(spot.id) { now } >= 900
        }
        fixed.forEach { firstSeen.remove(it.id) }
        missingSince.keys.retainAll(fixed.map { it.id }.toSet())
        return fixed
    }
}

// Place the oval rug only if the measured floor actually supports its footprint.
internal fun floorRug(flat:List<Surface>,spots:List<Spot>):Point? {
    val xs=listOf(0f,-.42f,.42f)
    for (s in flat.filter { it.type=="FLOOR" && it.valid && it.points.all { p->abs(p.y)<.16f } }) {
        val y=s.points.map { it.y }.average().toFloat()
        if (s.points.any { abs(it.y-y)>.06f }) continue
        val patch=Patch(s){UV(it.x,it.z)}
        for (z in listOf(-.85f,-1.23f,-1.57f)) for (x in xs) {
            if (spots.any { it.kind!=Kind.GARLAND && hypot((x-it.point.x)/.91f,(z-it.point.z)/.71f)<1 }) continue
            if((-5..5).all { i->(-4..4).all { j->
                i*i/25f+j*j/16f>1f || patch.contains(x+i*.15f,z+j*.123f)
            } }) return Point(x,y+.017f,z)
        }
    }
    return null
}
