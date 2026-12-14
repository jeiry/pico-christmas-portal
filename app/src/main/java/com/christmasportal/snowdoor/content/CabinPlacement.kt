package com.christmasportal.snowdoor.content

import kotlin.math.*

internal const val DISK_SCALE = 1.34f
// mailroof.glb rotates around (0, .104, -.347). Its swept XZ radius is 1.036,
// larger than the .462 base and the raised disk, even when turning the open box.
internal fun cabinRadius(scale:Float) = scale*1.05f + .025f

private class Obstacle(points:List<Point>,val type:String) {
    private val left=points.minOf { it.x }
    private val right=points.maxOf { it.x }
    // Do not put the tray underneath a desk, bed or cabinet top.
    private val low=if(type!="SCREEN") Float.NEGATIVE_INFINITY else points.minOf { it.y }
    private val high=points.maxOf { it.y }
    private val near=points.minOf { it.z }
    private val far=points.maxOf { it.z }

    fun intersects(p:Point,r:Float) = high>p.y+.012f && low<p.y+r &&
        hypot(p.x-p.x.coerceIn(left,right),p.z-p.z.coerceIn(near,far))<r
}

// A wall is finite. Do not reject a placement just because a wall in another
// part of the scan would intersect it if extended through the room.
private class CabinWall(val region:Region,points:List<Point>) {
    fun across(p:Point)=p.x*region.nz-p.z*region.nx
    val low=points.minOf { it.y }
    val high=points.maxOf { it.y }
    val a=points.minOf(::across)
    val b=points.maxOf(::across)
    fun blocks(p:Point,r:Float,eye:Point):Boolean {
        if(high<p.y || low>p.y+r)return false
        fun depth(q:Point)=q.x*region.nx+q.z*region.nz-region.d
        val d=depth(p)
        val u=across(p)
        if(hypot(d,u-u.coerceIn(a,b))<r)return true
        val e=depth(eye)
        if(d*e>=0f)return false
        val t=e/(e-d)
        return across(eye)*(1-t)+u*t in a..b
    }
}

internal fun SnowWindow.isLeft(eye:Point,p:Point) =
    (eye.z-center.z)*(p.x-eye.x) < (center.x-eye.x)*(eye.z-p.z)

internal class CabinPlacement(private val w:SnowWindow,val eye:Point,private val plan:WinterPlan,
                              private val flat:List<Surface>,private val chunks:List<ScanBlock> = emptyList()) {
    private val walls=plan.sheets.filter { it.finish==Finish.WALL }.flatMap { s ->
        s.regions.filter { it.end>it.first }.map { CabinWall(it,s.positions.subList(it.first,it.end)) }
    }
    private val obstacles=buildList {
        for(s in flat)if(s.type in blockers && s.valid)add(Obstacle(s.points,s.type))
        for(s in plan.sheets)if(s.finish==Finish.QUILT && s.positions.isNotEmpty())add(Obstacle(s.positions,"BED"))
    }
    private fun bearing(p:Point)=atan2(p.x-eye.x,eye.z-p.z)
    private val facing=bearing(w.center)
    private val ends=listOf(-FRAME,FRAME).map { w.front(it*w.width,-FRAME*w.height,PORTAL_OFFSET) }
    private val left=ends.minOf { arc(bearing(it)-facing) }
    private val right=ends.maxOf { arc(bearing(it)-facing) }
    private val bottom=ends.minOf { atan2(it.y-eye.y,it.distance(eye)) }
    private val trim=PORTAL_OFFSET+.008f+.206f*min(w.width,w.height)

    fun angle(p:Point)=arc(bearing(p)-facing)
    fun fits(p:Point,scale:Float,base:CabinBase?=null):Boolean {
        val r=cabinRadius(scale)
        val d=p.distance(eye)
        val angle=angle(p)
        if(d !in max(.46f,r+.17f)..1.72f || abs(angle)>1.48f || p.y>eye.y-.17f)return false
        // Physical clearance remains necessary even if the box looks below the opening.
        val depth=w.depth(p)
        if(depth<r || depth<trim+r && abs(w.across(p))<FRAME*w.width+r)return false
        if(walls.any { it.blocks(p,r,eye) } || obstacles.any { !(base==CabinBase.BED && it.type=="BED") && it.intersects(p,r) })return false

        // Keep the entire swept volume clear of the view from the original eye.
        val half=asin(r/d)
        val above=p.y+r-eye.y
        return angle+half<left || angle-half>right ||
            atan2(above,if(above<0f)d+r else d-r)<bottom
    }

    fun supported():Spot? {
        val floor=plan.sheets.firstOrNull { it.finish==Finish.FLOOR }?.regions?.firstOrNull()?.d
        val tables=measuredTops(flat,chunks,"TABLE").filter {
            it.centerY-(floor ?: 0f) in .32f..1.32f
        }
        if(tables.isNotEmpty())SupportMap(tables).find(this,CabinBase.TABLE)?.let { return it }
        val quilt=plan.sheets.firstOrNull { it.finish==Finish.QUILT }
        quilt?.quiltMap?.find(this,CabinBase.BED)?.let { return it }
        // The last option is a present resting directly on the scanned floor.
        // The quilt and the patched floor mesh cannot supply new ground truth.
        if(floor==null)return null
        val ground=measuredTops(flat,chunks,"FLOOR").filter { abs(it.centerY-floor)<.034f }
        if(ground.isEmpty())return null
        return SupportMap(ground).find(this,CabinBase.FLOOR)?.let {
            it.copy(point=it.point.copy(y=floor+.001f))
        }
    }

    private companion object {
        val blockers=setOf("SCREEN","CABINET","BED","SOFA","TABLE","CHAIR","DOOR","HUMAN")
    }
}
