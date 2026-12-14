package com.christmasportal.snowdoor.content

import kotlin.math.*

// sash.glb spans ±0.6225 in X and -0.593..0.617 in Y. Reserve the whole
// sill, crest and a tracking margin on all sides, not just the Portal plane.
internal const val FRAME=.625f
private const val EDGE=.045f
internal enum class WindowSource { PLANE, MESH, WALL }
internal data class SnowWindow(
    val center: Point, val yaw: Float, val width: Float, val height: Float, val source: WindowSource
) {
    val nx = sin(yaw)
    val nz = cos(yaw)
    fun across(p: Point) = (p.x-center.x)*nz-(p.z-center.z)*nx
    fun depth(p: Point) = (p.x-center.x)*nx+(p.z-center.z)*nz
    fun overlaps(spot: Spot): Boolean {
        if (spot.kind!=Kind.GARLAND) return false
        val angle=spot.yaw-yaw
        val half=1.25f*spot.scale
        return abs(depth(spot.point))<.38f+abs(sin(angle))*half &&
            abs(across(spot.point))<width*FRAME+.12f+abs(cos(angle))*half &&
            abs(spot.point.y-center.y)<height*FRAME+spot.scale*.53f+.07f
    }
}

internal data class ShellResult(val plan: WinterPlan, val window: SnowWindow?, val patches: Int)

private const val CELL = .055f
private const val GAP = 9 // Only bridge a gap when there is measured support on both sides.
private data class Face(val a:Point,val b:Point,val c:Point)
private data class Exclusion(val label:String,val points:List<Point>)

private data class Basis(val kind:Finish, val nx:Float, val nz:Float, val d:Float) {
    val wall = kind==Finish.WALL
    val yaw get() = atan2(nx,nz)
    fun u(p:Point) = if (wall) p.x*nz-p.z*nx else p.x
    fun v(p:Point) = if (wall) p.y else p.z
    fun dist(p:Point) = if (wall) p.x*nx+p.z*nz-d else p.y-d
    fun xyz(u:Float,v:Float) = if (wall) Point(u*nz+d*nx,v,-u*nx+d*nz) else Point(u,d,v)
    fun fits(f:Face) = abs(dist(f.a))<.115f && abs(dist(f.b))<.115f && abs(dist(f.c))<.115f
    fun same(b: Basis) = nx*b.nx+nz*b.nz>.985f && abs(d-b.d)<.16f
}

private fun vertical(points:List<Point>): Basis? {
    if (points.size<3) return null
    val a=points.maxBy { it.distance(points.first()) }
    val b=points.maxBy { it.distance(a) }
    val width=a.distance(b)
    if (width<.24f) return null
    var nx=(b.z-a.z)/width
    var nz=-(b.x-a.x)/width
    if (a.x*nx+a.z*nz>0f) { nx = -nx; nz = -nz }
    val d=points.map { it.x*nx+it.z*nz }.average().toFloat()
    if (d>-.26f || d< -7.5f) return null
    val basis=Basis(Finish.WALL,nx,nz,d)
    return basis.takeIf { points.all { abs(basis.dist(it))<.16f } }
}

private fun opening(points:List<Point>,source:WindowSource): SnowWindow? {
    val b=vertical(points) ?: return null
    val lo=points.minOf(b::u)
    val hi=points.maxOf(b::u)
    val bottom=max(.72f,points.minOf { it.y })
    val top=min(2.55f,points.maxOf { it.y })
    if (top-bottom<.49f || hi-lo<.52f || b.d>-.62f) return null
    val w=min(1.595f,(hi-lo-2*EDGE)/(2*FRAME))
    val h=min(1.21f,(top-bottom-2*EDGE)/(2*FRAME))
    val p=b.xyz((lo+hi)/2,(bottom+top)/2)
    return SnowWindow(p,b.yaw,min(w,h*1.82f),min(h,w*1.45f),source)
}

private data class Box(val l:Float,val r:Float,val low:Float,val high:Float) {
    fun covers(x:Float,y:Float) = x in l..r && y in low..high
    fun intersects(other:Box) = r>=other.l && l<=other.r && high>=other.low && low<=other.high
}

// Project a detected monitor in front of the wall from the actual eye point.
// Use this only for window selection, never erase a screen-shaped hole behind the desk.
private fun projectScreens(b:Basis,eye:Point,all:List<Exclusion>):List<Box> =
    all.filter { it.label=="SCREEN" }.mapNotNull { ex ->
        val projected=ex.points.mapNotNull project@ { p ->
            val de=b.dist(eye);val dp=b.dist(p)
            if(dp< -.18f || de-dp<.28f) return@project null
            val k=de/(de-dp)
            Point(eye.x+(p.x-eye.x)*k,eye.y+(p.y-eye.y)*k,eye.z+(p.z-eye.z)*k)
        }
        if(projected.isEmpty()) null else Box(projected.minOf(b::u)-.065f,projected.maxOf(b::u)+.065f,
            projected.minOf(b::v)-.065f,projected.maxOf(b::v)+.065f)
    }

private class Panel(val b:Basis) {
    val faces=mutableListOf<Face>()
    val holes=mutableListOf<Box>()
    private var x0=0f
    private var y0=0f
    private var w=0
    private var h=0
    private var cells=BooleanArray(0)
    private var coverage=BooleanArray(0)
    private fun x(i:Int) = x0+CELL*i
    private fun y(j:Int) = y0+CELL*j
    private fun col(u:Float) = floor((u-x0)/CELL).toInt().coerceIn(0,w-1)
    private fun row(v:Float) = floor((v-y0)/CELL).toInt().coerceIn(0,h-1)

    fun rasterize(exclusions:List<Exclusion>):Int {
        if (faces.isEmpty()) return 0
        var l=8f;var r= -8f;var low=8f;var high= -8f
        fun include(p:Point) {
            l=min(l,b.u(p)); r=max(r,b.u(p))
            low=min(low,b.v(p)); high=max(high,b.v(p))
        }
        for(f in faces){ include(f.a);include(f.b);include(f.c) }
        x0=floor(l/CELL)*CELL
        y0=floor(low/CELL)*CELL
        w=ceil((r-x0)/CELL).toInt().coerceIn(1,300)
        h=ceil((high-y0)/CELL).toInt().coerceIn(1,300)
        cells=BooleanArray(w*h)
        for(f in faces) {
            val ax=b.u(f.a); val bx=b.u(f.b); val cx=b.u(f.c)
            val ay=b.v(f.a); val by=b.v(f.b); val cy=b.v(f.c)
            val det=(bx-ax)*(cy-ay)-(cx-ax)*(by-ay)
            if (abs(det)<.000001f) continue
            for(j in row(minOf(ay,by,cy))..row(maxOf(ay,by,cy))) {
                val dy=y(j)+CELL/2-ay
                for(i in col(minOf(ax,bx,cx))..col(maxOf(ax,bx,cx))) {
                    val dx=x(i)+CELL/2-ax
                    val s=(dx*(cy-ay)-dy*(cx-ax))/det
                    val t=(dy*(bx-ax)-dx*(by-ay))/det
                    if(s>=-.0001f && t>=-.0001f && s+t<=1.0001f) cells[j*w+i]=true
                }
            }
        }
        // Compute both axes from the original masks. Never grow a patch from an earlier patch.
        val raw=cells.copyOf()
        fun bridge(start:Int,stride:Int,n:Int) {
            var last= -1
            for(k in 0 until n) if (raw[start+k*stride]) {
                if(last>=0 && k-last<=GAP+1)
                    for(m in last+1 until k) cells[start+m*stride]=true
                last=k
            }
        }
        for(j in 0 until h) bridge(j*w,1,w)
        for(i in 0 until w) bridge(i,w,h)
        if(b.wall)coverage=cells.copyOf()
        for(ex in exclusions) {
            val pts=ex.points
            if (pts.isEmpty() || pts.none { abs(b.dist(it))<.24f }) continue
            // A screen/window touching the corner edge-on does not open a
            // second slit on the perpendicular wall. Keep its projection for
            // view exclusion and leave the facing panel's cutout intact.
            if(b.wall && (ex.label=="SCREEN" || ex.label=="WINDOW")){
                val across=pts.maxOf(b::u)-pts.minOf(b::u)
                val depth=pts.maxOf(b::dist)-pts.minOf(b::dist)
                if(depth>.30f && across<min(.15f,.24f*depth))continue
            }
            val bottom=if(b.wall && ex.label=="DOOR") 0f else pts.minOf(b::v)
            holes.add(Box(pts.minOf(b::u)-.045f,pts.maxOf(b::u)+.045f,
                bottom-.045f,pts.maxOf(b::v)+.045f))
        }
        cutHoles()
        return cells.indices.count { cells[it] && !raw[it] }
    }

    private fun cutHoles() {
        for (hole in holes) {
            for(j in row(hole.low)..row(hole.high)) for(i in col(hole.l)..col(hole.r)) {
                if(hole.covers(x(i)+CELL/2,y(j)+CELL/2)) cells[j*w+i]=false
            }
        }
    }

    // Clip the measured span of each side wall to the slab occupied by
    // the trim. A long back wall can otherwise run right through the corner.
    fun crossing(target:Basis): Box? {
        if(!b.wall || w*CELL<.32f || h*CELL<.48f ||
           abs(b.nx*target.nx+b.nz*target.nz)>.91f)return null
        val a=b.xyz(x0,0f)
        val c=b.xyz(x(w),0f)
        val z0=target.dist(a)
        val dz=target.dist(c)-z0
        if(abs(dz)<.001f)return null
        val t0=(-.11f-z0)/dz
        val t1=(.36f-z0)/dz
        val lo=max(0f,min(t0,t1))
        val hi=min(1f,max(t0,t1))
        if(lo>hi)return null
        val u=target.u(a)
        val du=target.u(c)-u
        return Box(u+min(lo*du,hi*du)-.055f,u+max(lo*du,hi*du)+.055f,y0,y(h))
    }

    fun bestWallWindow(aim:Aim?,occluders:List<Exclusion>,panels:List<Panel>): Pair<SnowWindow,Float>? {
        if(!b.wall || b.d>-.78f || w<12 || h<10) return null
        val eye=aim?.eye ?: defaultHead.eye
        if (b.dist(eye)<.69f) return null
        val lowerLimit=if(aim==null).64f else (aim.height-.76f).coerceIn(.16f,.64f)
        val shadows=projectScreens(b,eye,occluders)+panels.mapNotNull { it.crossing(b) }
        val sums=IntArray((w+1)*(h+1))
        fun sum(i:Int,j:Int)=sums[j*(w+1)+i]
        for(j in 0 until h) for(i in 0 until w) {
            sums[(j+1)*(w+1)+i+1]=sum(i,j+1)+sum(i+1,j)-sum(i,j)+if(cells[j*w+i]) 1 else 0
        }
        var best:Pair<SnowWindow,Float>?=null
        for ((cols,rows) in listOf(29 to 21,26 to 19,23 to 17,19 to 15,15 to 12,12 to 10,10 to 8)) {
            val width=cols*CELL;val height=rows*CELL
            if(width>1.05f*b.dist(eye) || height>.87f*b.dist(eye))continue
            val padX=ceil((FRAME-.5f)*cols+EDGE/CELL).toInt()
            val padY=ceil((FRAME-.5f)*rows+EDGE/CELL).toInt()
            for (i in padX..w-cols-padX) for (j in padY..h-rows-padY) {
                val l=i-padX;val r=i+cols+padX;val low=j-padY;val high=j+rows+padY
                val box=Box(x(l),x(r),y(low),y(high))
                if(box.low<lowerLimit || box.high>2.58f || holes.any { it.intersects(box) } || shadows.any { it.intersects(box) }) continue
                val occupied=sum(r,high)-sum(l,high)-sum(r,low)+sum(l,low)
                if(occupied!=(r-l)*(high-low))continue
                val p=b.xyz((box.l+box.r)/2,(box.low+box.high)/2)
                val d=p.distance(eye)
                if(d>5f || b.dist(eye)/d<.61f) continue
                val score=if(aim!=null) aim.score(p,cols*CELL) ?: continue
                    else cols*CELL-.7f*abs(p.y-1.50f)-.5f*p.z/d-.4f*abs(b.u(p))/d-.10f*abs(d-2)
                if(best==null || score>best.second) {
                    best=SnowWindow(p,b.yaw,cols*CELL,rows*CELL,WindowSource.WALL) to score
                }
            }
        }
        return best
    }

    // Work on a copy of the measured footprint *after* window fitting. A seam
    // repair may never become evidence for placing a frame or another repair.
    val supported get()=if(w>=13 && h>=14)cells.count { it } else 0

    fun joint(other:Panel):Float? {
        val q=other.b
        if(!b.wall || !q.wall || min(y(h),other.y(other.h))-max(y0,other.y0)<.72f)return null
        val slope=b.nz*q.nx-b.nx*q.nz
        if(abs(slope)<.68f)return null
        val u= -q.dist(b.xyz(0f,0f))/slope
        val v=q.u(b.xyz(u,0f))
        if(min(abs(u-x0),abs(u-x(w)))>.52f || min(abs(v-other.x0),abs(v-other.x(other.w)))>.52f)return null
        return u
    }

    private fun pad(n:Int) {
        val width=w+2*n
        val grid=BooleanArray(width*(h+2*n))
        for(j in 0 until h) cells.copyInto(grid,(j+n)*width+n,j*w,(j+1)*w)
        x0-=n*CELL;y0-=n*CELL
        w=width;h+=n*2;cells=grid
    }

    // A supported run on a measured plane becomes one piece of joinery. The
    // old renderer traced every 55 mm scan cell around curtains and bedding.
    // Selection has already run against the original, more conservative mask.
    val topEdge=mutableListOf<Point>()
    fun finishWall(joints:List<Float>,lid:Float?,floor:Float?,window:SnowWindow?):Int {
        val initial=cells.count { it }
        if(initial==0)return 0
        val original=coverage
        val cols=IntArray(w){ i -> (0 until h).count { original[it*w+i] } }
        val anchors=cols.indices.filter { cols[it]>=10 }
        val bands=mutableListOf<IntRange>()
        var first= -1;var last= -1
        for(i in anchors){
            if(first<0 || i-last>GAP+1){
                if(first>=0)bands.add(first..last)
                first=i
            }
            last=i
        }
        if(first>=0)bands.add(first..last)
        val rects=mutableListOf<Box>()
        for(range in bands){
            if(range.count()<8 || range.sumOf { cols[it] }<132)continue
            val mid=window?.let { b.u(it.center) } ?: 0f
            val frame=window!=null && abs(b.dist(window.center))<.12f &&
                abs(cos(b.yaw-window.yaw))>.96f && mid in x(range.first)..x(range.last+1)
            val bottom=range.mapNotNull { i->(0 until h).firstOrNull { original[it*w+i] } }.sorted()
            val top=range.mapNotNull { i->(h-1 downTo 0).firstOrNull { original[it*w+i] } }.sorted()
            val trim=bottom.size/12
            var lo=y(bottom[trim])
            var hi=y(top[top.lastIndex-trim]+1)
            var left=x(range.first);var right=x(range.last+1)
            // Extend behind an obstruction only on the measured vertical plane.
            if(floor!=null && lo-floor in -.12f..(if(hi-lo>.88f)1.34f else 1.06f))lo=floor
            if(lid!=null && lid-hi in -.17f.. .87f)hi=lid
            if(frame){
                lo=min(lo,window.center.y-window.height*FRAME)
                hi=max(hi,window.center.y+window.height*FRAME)
            }
            for(u in joints){
                if(left-u in -.03f.. .55f)left=min(left,u-.012f)
                if(u-right in -.03f.. .55f)right=max(right,u+.012f)
            }
            if(hi-lo>.53f)rects.add(Box(left,right,lo,hi))
        }
        val extra=26
        val lower=y0
        val upper=y(h)
        pad(extra)
        cells.fill(false)
        for(r in rects) {
            val i0=col(r.l+.002f);val i1=col(r.r-.002f)
            val j0=row(max(r.low,lower-extra*CELL)+.002f)
            val j1=row(min(r.high,upper+extra*CELL)-.002f)
            for(j in j0..j1)cells.fill(true,j*w+i0,j*w+i1+1)
            if(lid!=null && abs(r.high-lid)<.21f){
                topEdge.add(b.xyz(x(i0),lid));topEdge.add(b.xyz(x(i1+1),lid))
            }
        }
        cutHoles()
        return max(0,cells.count { it }-initial)
    }

    // Close the last few strips between the floor and the foot of a measured
    // wall. Sample only the original floor, and keep doorways and holes clear.
    fun closeSkirting(walls:List<Panel>):Int {
        if(cells.none { it } || walls.isEmpty())return 0
        val before=cells.count { it }
        pad(8)
        val original=cells.copyOf()
        val reach=.39f
        for(j in 0 until h)for(i in 0 until w){
            val k=j*w+i
            if(original[k])continue
            val px=x(i)+CELL*.5f;val pz=y(j)+CELL*.5f
            val p=Point(px,b.d,pz)
            for(wall in walls){
                val q=wall.b
                val gap=q.dist(p)
                if(gap !in 0f..reach)continue
                val u=q.u(p)
                if(u !in wall.x0..wall.x(wall.w) || b.d+.08f !in wall.y0..wall.y(wall.h) ||
                   !wall.cells[wall.row(b.d+.08f)*wall.w+wall.col(u)])continue
                for(step in 1..8){
                    val d=step*CELL
                    if(d+gap>reach+CELL)break
                    val xx=px+q.nx*d;val zz=pz+q.nz*d
                    if(holes.any { it.covers(xx,zz) })break
                    if(original[row(zz)*w+col(xx)]){
                        cells[k]=true
                        break
                    }
                }
                if(cells[k])break
            }
        }
        cutHoles()
        return cells.count { it }-before
    }

    fun discardSpecks(minimum:Int) {
        // Retain connected floor regions, never isolated scan ribbons at a door.
        val seen=BooleanArray(cells.size)
        val queue=IntArray(cells.size)
        for(index in cells.indices){
            if(!cells[index] || seen[index])continue
            var size=0;var cursor=0
            var l=w;var r=0;var t=0;var low=h
            fun add(i:Int){
                if(i in cells.indices && cells[i] && !seen[i]){
                    seen[i]=true;queue[size++]=i
                }
            }
            add(index)
            while(cursor<size){
                val k=queue[cursor++]
                val i=k%w;val j=k/w
                l=min(l,i);r=max(r,i);t=max(t,j);low=min(low,j)
                if(i>0)add(k-1)
                if(i+1<w)add(k+1)
                add(k+w);add(k-w)
            }
            if(size<minimum || r-l<4 || t-low<4)for(k in 0 until size)cells[queue[k]]=false
        }
    }

    // Use a continuous plane through the observed ceiling perimeter and the
    // measured wall tops. Clip real holes in vector space before triangulation.
    fun ceiling(sheet:Sheet,walls:List<Panel>){
        val y=b.d
        val perimeter=faces.flatMap { listOf(it.a,it.b,it.c) }.map { it.copy(y=y) }.toMutableList()
        for(wall in walls)perimeter.addAll(wall.topEdge)
        for((i,a) in walls.withIndex())for(c in walls.drop(i+1)){
            if(a.topEdge.isEmpty() || c.topEdge.isEmpty())continue
            val s=a.b.nz*c.b.nx-a.b.nx*c.b.nz
            if(abs(s)<.72f)continue
            val corner=a.b.xyz(-c.b.dist(a.b.xyz(0f,y))/s,y)
            // A pair of nearby wall ends can establish a corner above a curtain.
            if(a.topEdge.minOf { it.distance(corner) }<=1.24f &&
                c.topEdge.minOf { it.distance(corner) }<=1.24f)perimeter.add(corner)
        }
        val points=perimeter.distinct().sortedWith(compareBy({it.x},{it.z}))
        if(points.size<3)return
        fun cross(a:Point,c:Point,p:Point)=(c.x-a.x)*(p.z-a.z)-(c.z-a.z)*(p.x-a.x)
        fun half(ps:List<Point>):List<Point>{
            val q=mutableListOf<Point>()
            for(p in ps){
                while(q.size>=2 && cross(q[q.size-2],q.last(),p)<=.00001f)q.removeAt(q.lastIndex)
                q.add(p)
            }
            return q.dropLast(1)
        }
        val hull=half(points)+half(points.asReversed())
        // Overlap the back of the top moulding by a few centimetres.
        val centerX=hull.map { it.x }.average().toFloat()
        val centerZ=hull.map { it.z }.average().toFloat()
        var pieces=listOf(hull.map { p->
            val k=.068f/max(.3f,hypot(p.x-centerX,p.z-centerZ))
            Point(p.x+(p.x-centerX)*k,y,p.z+(p.z-centerZ)*k)
        })
        for(hole in holes){
            val edges=listOf<(Point)->Float>({it.x-hole.l},{hole.r-it.x},{it.z-hole.low},{hole.high-it.z})
            val remains=mutableListOf<List<Point>>()
            for(poly in pieces){
                if(poly.all { it.x<hole.l } || poly.all { it.x>hole.r } ||
                    poly.all { it.z<hole.low } || poly.all { it.z>hole.high }){
                    remains.add(poly);continue
                }
                var inner=poly
                for(edge in edges){
                    if(inner.size<3)break
                    val outside=mutableListOf<Point>();val inside=mutableListOf<Point>()
                    var a=inner.last()
                    for(c in inner){
                        val da=edge(a);val dc=edge(c)
                        if((da<0f)!=(dc<0f)){
                            val f=da/(da-dc)
                            val hit=Point(a.x+f*(c.x-a.x),y,a.z+f*(c.z-a.z))
                            outside.add(hit);inside.add(hit)
                        }
                        if(dc<0f)outside.add(c) else inside.add(c)
                        a=c
                    }
                    if(outside.size>=3)remains.add(outside)
                    inner=inside
                }
            }
            if(remains.size>3000)return
            pieces=remains
        }
        for(poly in pieces)for(i in 1 until poly.lastIndex){
            val area=abs(cross(poly[0],poly[i],poly[i+1]))*.5f
            if(area<.000001f || sheet.count>=17998)continue
            for(v in listOf(poly[0],poly[i],poly[i+1])){
                sheet.positions.add(v);sheet.uv.add(shellUV(b.kind,v.x,v.z))
            }
            sheet.area+=area
        }
    }

    fun emit(sheet:Sheet,window:SnowWindow?,floor:Float?,walls:List<Panel>) {
        if (cells.isEmpty()) return
        if (window!=null && b.wall && abs(b.dist(window.center))<.35f &&
            abs(cos(b.yaw-window.yaw))>.86f) {
            val mid=b.u(window.center)
            holes.add(Box(mid-window.width/2,mid+window.width/2,
                window.center.y-window.height/2,window.center.y+window.height/2))
            cutHoles()
        }
        fun vertex(i:Int,j:Int) {
            val u=x(i);val v=if(b.wall && floor!=null)max(floor,y(j)) else y(j)
            var p=b.xyz(u,v)
            // The last floor cell may round away from an adjoining wall by
            // half a step. Snap that edge only, keeping door cutouts intact.
            if(b.kind==Finish.FLOOR){
                for(wall in walls){
                    val q=wall.b
                    val gap=q.dist(p)
                    if(gap>0f && gap<=.51f*CELL && q.u(p) in wall.x0..wall.x(wall.w))
                        p=Point(p.x-(gap+.002f)*q.nx,p.y,p.z-(gap+.002f)*q.nz)
                }
            }
            sheet.positions.add(p)
            sheet.uv.add(if(b.wall)shellUV(b.kind,u,v-(floor ?: 0f)) else shellUV(b.kind,p.x,p.z))
        }
        // Merge adjacent cells into rectangles, avoiding duplicate coplanar geometry.
        for(j in 0 until h) for(i in 0 until w) {
            if(!cells[j*w+i]) continue
            if(sheet.count>=17998) return
            var end=i+1
            while(end<w && cells[j*w+end]) end++
            var top=j+1
            while(top<h && (i until end).all { cells[top*w+it] }) top++
            for (r in j until top) cells.fill(false,r*w+i,r*w+end)
            vertex(i,j);vertex(end,j);vertex(end,top)
            vertex(i,j);vertex(end,top);vertex(i,top)
            sheet.area+=(end-i)*(top-j)*CELL*CELL
        }
    }
}

// TextureResource from an Android bitmap has V=0 at the bottom in the headset.
internal fun shellUV(kind:Finish,u:Float,v:Float):TileUV = when(kind) {
    Finish.WALL -> TileUV(u/1.5f,(v/3f).coerceIn(0f,1f))
    Finish.SKY -> TileUV(u/2.4f,v/2.4f)
    else -> TileUV(u/1.6f,v/1.6f)
}

private val protectedLabels = setOf("WINDOW","SCREEN","DOOR","OPENING","HUMAN","VIRTUAL_WALL","STAIRWAY")

internal fun completeShell(flat:List<Surface>,blocks:List<ScanBlock>,raw:WinterPlan,windowReady:Boolean=true,aim:Aim?=null):ShellResult {
    val panels=mutableListOf<Panel>()
    fun panel(b:Basis): Panel = panels.firstOrNull { it.b.kind==b.kind && it.b.same(b) }
        ?: Panel(b).also { panels.add(it) }
    val holes=mutableListOf<Exclusion>()
    val real=mutableListOf<SnowWindow>()
    val meshWindows=mutableListOf<List<Point>>()
    for (s in flat.filter { it.valid }) {
        if (s.type in protectedLabels) holes.add(Exclusion(s.type,s.points))
        if (s.type=="WINDOW") opening(s.points,WindowSource.PLANE)?.let(real::add)
        if (s.type=="WALL") vertical(s.points)?.let { panel(it) }
    }
    for (block in blocks) {
        if (block.labels.size!=block.points.size) continue
        val groups=mutableMapOf<String,MutableList<Point>>()
        block.labels.forEachIndexed { i,label ->
            val p=block.points[i]
            if(label in protectedLabels && p.x.isFinite() && p.y.isFinite() && p.z.isFinite())
                groups.getOrPut(label){mutableListOf()}.add(p)
        }
        for ((label,pts) in groups) {
            holes.add(Exclusion(label,pts))
            if(label=="WINDOW") meshWindows.add(pts)
        }
    }
    if(real.isEmpty()) {
        meshWindows.forEach { opening(it,WindowSource.MESH)?.let(real::add) }
        if(real.isEmpty() && meshWindows.size>1) {
            val all=meshWindows.flatten()
            val b=vertical(all)
            if(b!=null) {
                val spans=meshWindows.map { it.minOf(b::u) to it.maxOf(b::u) }.sortedBy { it.first }
                var end=spans.first().second
                if(spans.all { val near=it.first<=end+.12f; end=max(end,it.second); near })
                    opening(all,WindowSource.MESH)?.let(real::add)
            }
        }
    }

    val structural=setOf(Finish.WALL,Finish.FLOOR,Finish.SKY)
    fun accept(kind:Finish,f:Face) {
        if(kind!=Finish.WALL) {
            val y=(f.a.y+f.b.y+f.c.y)/3
            if (kind==Finish.FLOOR && abs(y)>.45f || kind==Finish.SKY && y<1.85f) return
            val basis=Basis(kind,0f,0f,y)
            if(!basis.fits(f)) return
            val target=panels.firstOrNull { it.b.kind==kind && abs(it.b.d-y)<.15f }
            if (target!=null) target.faces.add(f)
            else if (panels.count { it.b.kind==kind }<3) panel(basis).faces.add(f)
        } else {
            val match=panels.firstOrNull { it.b.wall && it.b.fits(f) }
            if(match!=null) match.faces.add(f)
            else if(panels.size<32) {
                val basis=vertical(listOf(f.a,f.b,f.c)) ?: return
                panel(basis).faces.add(f)
            }
        }
    }
    // Use both sensors instead of dropping an entire group when its total area is smaller.
    for(s in flat) {
        val kind=when(s.type) {
            "FLOOR" -> Finish.FLOOR
            "CEILING" -> Finish.SKY
            "WALL" -> Finish.WALL
            else -> continue
        }
        if(!s.valid || s.points.any { it.distance()>8f || it.y !in -.5f..5f }) continue
        for(i in 0 until s.indices.size-2 step 3) {
            accept(kind,Face(s.points[s.indices[i]],s.points[s.indices[i+1]],s.points[s.indices[i+2]]))
        }
    }
    for(sheet in (raw.sheets+raw.scannedSheets).distinct()) if (sheet.finish in structural) {
        val p=sheet.positions
        for(i in p.indices step 3) accept(sheet.finish,Face(p[i],p[i+1],p[i+2]))
    }
    var patches=panels.sumOf { it.rasterize(holes) }
    val eye=aim?.eye ?: defaultHead.eye
    val viable=if(!windowReady) emptyList() else real.map { w ->
        val k=minOf(1f,1.05f*w.depth(eye)/w.width,.87f*w.depth(eye)/w.height)
        w.copy(width=w.width*k,height=w.height*k)
    }.filter { w ->
        val d=w.center.distance(eye)
        val basis=Basis(Finish.WALL,w.nx,w.nz,w.center.x*w.nx+w.center.z*w.nz)
        val mid=basis.u(w.center)
        val hw=w.width*FRAME+EDGE;val hh=w.height*FRAME+EDGE
        val box=Box(mid-hw,mid+hw,w.center.y-hh,w.center.y+hh)
        w.width>=.33f && w.height>=.30f && panels.none { it.crossing(basis)?.intersects(box)==true } &&
            d<=5.5f && w.depth(eye)/d>.5f && (aim==null || aim.score(w.center,w.width)!=null) &&
            projectScreens(basis,eye,holes).none { it.intersects(box) } &&
            holes.none { ex ->
                val pts=ex.points
                ex.label!="WINDOW" && pts.any { abs(w.depth(it))<.25f } &&
                    pts.minOf(w::across)<hw && pts.maxOf(w::across)>-hw &&
                    (ex.label=="DOOR" || pts.minOf { it.y }<box.high) &&
                    pts.maxOf { it.y }>box.low
            }
    }
    val measured=viable.map { w-> w to ((aim?.score(w.center,w.width) ?: (w.width*w.height-.2f*w.center.z))+
        (if(aim?.pinned==true).18f else .80f)) }.maxByOrNull { it.second }
    val virtual=if(!windowReady || (aim==null && measured!=null)) null
        else panels.mapNotNull { it.bestWallWindow(aim,holes,panels) }.maxByOrNull { it.second }
    val window=listOfNotNull(measured,virtual).maxByOrNull { it.second }?.first
    val walls=panels.filter { it.b.wall && it.supported>=250 }
    val lid=panels.filter { it.b.kind==Finish.SKY && it.supported>=240 }.maxByOrNull { it.supported }
    val floor=panels.filter { it.b.kind==Finish.FLOOR && it.supported>=116 }.maxByOrNull { it.supported }
    val joints=walls.associateWith { a -> walls.mapNotNull(a::joint) }
    for(a in panels.filter { it.b.wall }){
        patches+=a.finishWall(joints[a].orEmpty(),lid?.b?.d,floor?.b?.d,window)
        a.discardSpecks(47)
    }
    for(a in panels.filter { it.b.kind==Finish.FLOOR })a.discardSpecks(125)

    if(floor!=null)patches+=floor.closeSkirting(walls)

    // Avoid projecting cloth onto chair legs, mixed mesh labels, monitors and
    // desk clutter. Use only large, consistently tracked furniture planes.
    val cloth=flat.filter { s ->
        s.valid && when(s.type){
            "TABLE" -> s.points.maxOf { it.y }-s.points.minOf { it.y }<.06f
            "CABINET","CURTAIN" -> vertical(s.points)!=null
            else -> false
        }
    }
    val result=winterPlan(cloth,emptyList()).sheets.filter { it.area>=.24f }
        .map { if(window!=null && !it.curtains.isEmpty) it.openCurtains(window) else it }
        .filter { it.count>0 }.toMutableList()
    bedding(flat,blocks,floor?.b?.d)?.let(result::add)
    for(kind in structural) {
        val out=Sheet(kind)
        for(panel in panels.filter { it.b.kind==kind }.sortedByDescending { it.supported }){
            val first=out.positions.size
            if(kind==Finish.SKY){
                if(panel===lid)panel.ceiling(out,walls)
            }else if(kind!=Finish.FLOOR || floor==null || panel===floor)panel.emit(out,window,floor?.b?.d,walls)
            if(out.positions.size>first)out.regions.add(Region(first,out.positions.size,panel.b.nx,panel.b.nz,panel.b.d,floor?.b?.d))
        }
        if(out.count>0) result.add(out)
        else if(panels.none { it.b.kind==kind && it.faces.isNotEmpty() }) {
            raw.sheets.find { it.finish==kind }?.let(result::add)
        }
    }
    return ShellResult(WinterPlan(result,raw.meshLayers),window,patches)
}

// Cut only the window out of near-wall curtain triangles. Keep the cloth at the sides,
// interpolate its UVs, and leave other furniture (including tablecloths) untouched.
private data class ClothVertex(val p:Point,val uv:TileUV) {
    fun mix(b:ClothVertex,t:Float):ClothVertex {
        fun f(a:Float,b:Float)=a+t*(b-a)
        return ClothVertex(Point(f(p.x,b.p.x),f(p.y,b.p.y),f(p.z,b.p.z)),
            TileUV(f(uv.u,b.uv.u),f(uv.v,b.uv.v)))
    }
}

private fun Sheet.openCurtains(w:SnowWindow):Sheet {
    val out=Sheet(finish)
    val planes=listOf<(Point)->Float>(
        { w.width/2+w.across(it) }, { w.width/2-w.across(it) },
        { w.height/2+it.y-w.center.y }, { w.height/2-it.y+w.center.y })
    fun emit(poly:List<ClothVertex>) {
        for(j in 1 until poly.size-1) {
            if(out.count>=18000) return
            val a=poly[0].p;val b=poly[j].p;val c=poly[j+1].p
            val nx=(b.y-a.y)*(c.z-a.z)-(b.z-a.z)*(c.y-a.y)
            val ny=(b.z-a.z)*(c.x-a.x)-(b.x-a.x)*(c.z-a.z)
            val nz=(b.x-a.x)*(c.y-a.y)-(b.y-a.y)*(c.x-a.x)
            val size=.5f*sqrt(nx*nx+ny*ny+nz*nz)
            if(size<.000001f) continue
            for(v in listOf(poly[0],poly[j],poly[j+1])) {
                out.positions.add(v.p);out.uv.add(v.uv)
            }
            out.area+=size
        }
    }
    for(i in positions.indices step 3) {
        var poly=List(3){ ClothVertex(positions[i+it],uv[i+it]) }
        if(!curtains[i/3] || poly.any { abs(w.depth(it.p))>.45f }) {
            emit(poly)
            continue
        }
        for(dist in planes) {
            if(poly.isEmpty()) break
            val outside=mutableListOf<ClothVertex>()
            val inside=mutableListOf<ClothVertex>()
            var a=poly.last()
            for (b in poly) {
                val da=dist(a.p);val db=dist(b.p)
                if((da<0f)!=(db<0f)) {
                    val hit=a.mix(b,da/(da-db))
                    inside.add(hit);outside.add(hit)
                }
                if(db<0f) outside.add(b) else inside.add(b)
                a=b
            }
            emit(outside)
            poly=inside
        }
    }
    return out
}
