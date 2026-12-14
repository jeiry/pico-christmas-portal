package com.christmasportal.snowdoor.content

import kotlin.math.*

internal fun arc(a:Float)=atan2(sin(a),cos(a))

// Bearing zero looks down Stage -Z. Positive is to the right.
internal data class Aim(val eye:Point,val bearing:Float,val height:Float,val pinned:Boolean=false) {
    fun at(distance:Float)=Point(eye.x+distance*sin(bearing),height,eye.z-distance*cos(bearing))
    fun error(p:Point)=abs(arc(atan2(p.x-eye.x,eye.z-p.z)-bearing))
    fun score(p:Point,width:Float):Float? {
        val angle=error(p)
        if (angle>(if(pinned) .38f else .58f))return null
        val d=p.distance(eye)
        if(d !in .62f..5.5f)return null
        // A seated viewer should not have to look up for a larger opening.
        val vertical=if(pinned)abs(p.y-height)*1.64f else abs(p.y-height)*3.6f+max(0f,p.y-eye.y)*3f
        return width*1.06f-angle*(if(pinned)3.5f else 2.6f)-vertical-.064f*abs(d-2f)
    }
}
internal data class Head(val eye:Point,val bearing:Float,val tilt:Float,val pitch:Float){
    fun aim()=Aim(eye,bearing,(eye.y-.08f).coerceIn(.50f,1.81f))
}
internal val defaultHead=Head(Point(0f,1.52f,0f),0f,0f,0f)
internal fun headFromPose(p:Point,x:Float,y:Float,z:Float,w:Float):Head? {
    if(!p.x.isFinite() || !p.z.isFinite() || p.y !in .45f..2.65f ||
        x*x+y*y+z*z+w*w !in .95f..1.05f)return null
    val yaw=atan2(-2f*(w*y+z*x),1f-2f*(x*x+y*y))
    val tilt=atan2(2f*(w*z+x*y),1f-2f*(x*x+z*z))
    return Head(p,yaw,tilt,asin((2f*(w*x-z*y)).coerceIn(-1f,1f)))
}

// Drag locally across the view, or turn the head while holding the star to reach adjacent walls.
internal class StarDrag(private val start:Head,private val initial:Aim) {
    var dx=0f;var dy=0f
    fun update(head:Head,x:Float=0f,y:Float=0f):Aim {
        dx+=x;dy+=y
        val turn=arc(head.bearing-start.bearing)
        val offset=(dx*1.26f).coerceIn(-1.15f,1.15f)
        val delta=if(abs(turn)<.17f)offset else turn+offset*.32f
        return Aim(head.eye,arc(initial.bearing+delta),(initial.height-dy*1.2f).coerceIn(.52f,2.17f),true)
    }
}

internal data class MapEdge(val a:Point,val b:Point)
// Reassemble only the miniature's rails. A scan produces many narrow rectangles
// above/below the same opening. A missing fragment must not become a row of posts.
internal fun pocketWalls(edges: List<MapEdge>):List<MapEdge> {
    val rails=mutableListOf<MapEdge>()
    for(edge in edges.sortedByDescending { it.a.distance(it.b) }) {
        val p=edge.a
        val size=p.distance(edge.b)
        if(size<.036f)continue
        val u=(edge.b.x-p.x)/size
        val v=(edge.b.z-p.z)/size
        fun along(q:Point)=(q.x-p.x)*u+(q.z-p.z)*v
        fun normal(q:Point)=(q.z-p.z)*u-(q.x-p.x)*v
        var low=0f;var high=size
        val it=rails.iterator()
        while(it.hasNext()){
            val other=it.next()
            if(abs(normal(other.a))>.016f || abs(normal(other.b))>.016f)continue
            val a=along(other.a);val b=along(other.b)
            if(min(a,b)>high+.076f || max(a,b)<low-.076f)continue
            low=minOf(low,a,b);high=maxOf(high,a,b)
            it.remove()
        }
        fun point(t:Float)=Point(p.x+u*t,.002f,p.z+v*t)
        rails.add(MapEdge(point(low),point(high)))
    }
    return rails.mapNotNull { e->
        val len=e.a.distance(e.b)
        val dx=(e.b.x-e.a.x)/len;val dz=(e.b.z-e.a.z)/len
        val center=-(e.a.x*dx+e.a.z*dz)
        val d=abs(e.a.x*dz-e.a.z*dx)
        if(d>.406f || d<.135f)return@mapNotNull null
        val half=sqrt(.414f*.414f-d*d)
        val l=max(0f,center-half);val h=min(len,center+half)
        fun at(t:Float)=Point(e.a.x+t*dx,.002f,e.a.z+t*dz)
        if(h-l<.094f || at((l+h)/2).z>.16f)null else MapEdge(at(l),at(h))
    }.sortedByDescending { it.a.distance(it.b) }.take(6)
}

internal class PocketMap(val w:SnowWindow,val origin:Point,val table:Spot,val tree:Spot?,plan:WinterPlan) {
    // The map faces the same wall as the snow window, with the viewer at its centre.
    private val extent=maxOf(w.center.distance(origin),table.point.distance(origin),tree?.point?.distance(origin)?:0f,1f)
    private val ratio=.333f/extent
    private fun raw(p:Point):Point{
        val x=(p.x-origin.x)*w.nz-(p.z-origin.z)*w.nx
        val z=(p.x-origin.x)*w.nx+(p.z-origin.z)*w.nz
        val s=ratio
        return Point(x*s,.013f,z*s)
    }
    fun project(p:Point):Point{
        val point=raw(p)
        val s=min(1f,.342f/max(.01f,point.distance()))
        return Point(point.x*s,.003f,point.z*s)
    }
    fun furniture(p:Point):Point{
        val q=project(p)
        val r=q.distance()
        if(r<.035f)return Point(-.184f,.003f,.008f)
        val k=r.coerceIn(.177f,.306f)/r
        return Point(q.x*k,.003f,q.z*k)
    }
    val walls=pocketWalls(buildList {
        val points=plan.sheets.find { it.finish==Finish.WALL }?.positions ?: return@buildList
        for(i in 0 until points.size-5 step 6)add(MapEdge(raw(points[i]),raw(points[i+1])))
    })
}
