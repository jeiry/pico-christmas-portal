package com.christmasportal.snowdoor.content

import kotlin.math.*

// Preserve the measured triangle boundary. No rectangle connecting two beds,
// pulling fabric up a headboard, or stretching it over a person or monitor.

internal fun bedding(planes:List<Surface>,chunks:List<ScanBlock>,floor:Float?):Sheet? {
    val base=floor ?: 0f
    val desk=planes.filter { it.valid && it.type in setOf("TABLE","CABINET","SCREEN","HUMAN","CHAIR") }
    fun blocked(x:Float,y:Float,z:Float)=desk.any { s->
        val p=s.points
        y in (p.minOf{it.y}-.10f)..(p.maxOf{it.y}+.10f) &&
        x in (p.minOf{it.x}-.05f)..(p.maxOf{it.x}+.05f) &&
        z in (p.minOf{it.z}-.05f)..(p.maxOf{it.z}+.05f)
    }
    data class Batch(val surface:List<TopFace>,val area:Float,val source:String)
    val choices=mutableListOf<Batch>()
    fun collect(faces:List<TopFace>,source:String){
        if(faces.isEmpty())return
        // Vertex hashing joins anchors that share an edge across a mesh block.
        val parents=IntArray(faces.size){it}
        fun root(i:Int):Int{
            var k=i
            while(parents[k]!=k){parents[k]=parents[parents[k]];k=parents[k]}
            return k
        }
        val first=HashMap<Long,Int>()
        for((i,t) in faces.withIndex())for(p in listOf(t.a,t.b,t.c)){
            val key=((p.x*25).roundToInt().toLong() shl 32)+((p.y*25).roundToInt() shl 16)+(p.z*25).roundToInt()
            val other=first.putIfAbsent(key,i) ?: continue
            parents[root(i)]=root(other)
        }
        for(group in faces.indices.groupBy(::root).values){
            val part=group.map { faces[it] }
            val area=part.sumOf { it.area.toDouble() }.toFloat()
            val known=part.filter { it.known }.sumOf { it.area.toDouble() }>=.025
            if(!known && area<.89f)continue
            val pts=part.flatMap { listOf(it.a,it.b,it.c) }
            val dx=pts.maxOf { it.x }-pts.minOf { it.x }
            val dz=pts.maxOf { it.z }-pts.minOf { it.z }
            if(!known && (floor==null || min(dx,dz)<.76f || max(dx,dz)<1.17f ||
                pts.maxOf{it.y}-pts.minOf{it.y}>.22f || area<.44f*dx*dz))continue
            choices.add(Batch(part,area,if(known)source else "LOW_$source"))
        }
    }
    fun append(faces:MutableList<TopFace>,p:List<Point>,ids:List<Int>,tags:List<String>,uniform:String?){
        if(uniform==null && tags.isNotEmpty() && tags.size!=p.size)return
        for(i in 0 until ids.size-2 step 3){
            if(faces.size>=18000)break
            val ai=ids[i];val bi=ids[i+1];val ci=ids[i+2]
            val a=p.getOrNull(ai) ?: continue
            val b=p.getOrNull(bi) ?: continue
            val c=p.getOrNull(ci) ?: continue
            fun label(j:Int)=uniform ?: tags.getOrNull(j) ?: "UNKNOWN"
            val labels=listOf(label(ai),label(bi),label(ci))
            if(labels.any { it!="BED" && it!="UNKNOWN" })continue
            val known=labels.count { it=="BED" }>=2
            // Without a measured floor the stage origin may sit above the bed.
            val range=when {
                !known -> .25f.. .68f
                floor==null -> -.50f..1.10f
                else -> .14f..1.04f
            }
            if(listOf(a,b,c).any { it.y-base !in range || !(it.distance()<=6.5f) })continue
            val x=b.x-a.x;val y=b.y-a.y;val z=b.z-a.z
            val u=c.x-a.x;val v=c.y-a.y;val w=c.z-a.z
            val projected=abs(x*w-z*u)
            if(projected<.00005f || hypot(y*w-z*v,x*v-y*u)>projected*(if(known).79f else .32f))continue
            if(blocked((a.x+b.x+c.x)/3,(a.y+b.y+c.y)/3,(a.z+b.z+c.z)/3))continue
            faces.add(TopFace(a,b,c,.5f*projected,known))
        }
    }
    val tagged=mutableListOf<TopFace>()
    for(s in planes)if(s.valid && (s.type=="BED" || s.type=="UNKNOWN")){
        val group=if(s.type=="BED")tagged else mutableListOf<TopFace>()
        append(group,s.points,s.indices,emptyList(),s.type)
        if(s.type!="BED")collect(group,"PLANE")
    }
    collect(tagged,"PLANE")
    val mesh=mutableListOf<TopFace>()
    for(b in chunks)append(mesh,b.points,b.indices,b.labels,null)
    collect(mesh,"MESH")
    val choice=choices.maxByOrNull {
        (if(it.source.startsWith("LOW_"))0f else 25f)+it.area*(if(it.source.endsWith("MESH"))1.22f else 1f)
    } ?: return null
    // One bed can be split across Plane and Mesh anchors. Keep the dominant
    // level, add adjacent tagged pieces and union their projected coverage.
    val selected=choice.surface.toMutableList()
    val level=(selected.sumOf { (it.area*it.centerY).toDouble() }/choice.area).toFloat()
    var x0=Float.MAX_VALUE;var z0=Float.MAX_VALUE
    var x1=-Float.MAX_VALUE;var z1=-Float.MAX_VALUE
    fun include(f:TopFace){
        for(p in listOf(f.a,f.b,f.c)){
            x0=min(x0,p.x);z0=min(z0,p.z);x1=max(x1,p.x);z1=max(z1,p.z)
        }
    }
    selected.forEach(::include)
    val extra=(tagged+mesh).filter { it.known && abs(it.centerY-level)<.087f }.toMutableList()
    val seen=selected.toHashSet()
    repeat(3){
        val iter=extra.iterator()
        while(iter.hasNext()){
            val f=iter.next()
            if(f in seen){iter.remove();continue}
            if(maxOf(f.a.x,f.b.x,f.c.x)<x0-.25f || minOf(f.a.x,f.b.x,f.c.x)>x1+.25f ||
               maxOf(f.a.z,f.b.z,f.c.z)<z0-.25f || minOf(f.a.z,f.b.z,f.c.z)>z1+.25f)continue
            include(f);selected.add(f);seen.add(f);iter.remove()
        }
    }
    val grid=SupportMap(selected)
    var masked=false
    val avoid=setOf("TABLE","CABINET","SCREEN","HUMAN","CHAIR","OPENING","STAIRWAY","DOOR")
    fun protect(points:List<Point>,type:String){
        val ceiling=level+if(type=="SCREEN") .18f else 1.25f
        if(points.isEmpty() || points.minOf { it.y }>ceiling || points.maxOf { it.y }<level-.085f)return
        grid.exclude(points)
        masked=true
    }
    for(s in planes)if(s.valid && s.type in avoid)protect(s.points,s.type)
    for(b in chunks)if(b.labels.size==b.points.size && b.labels.any { it in avoid }){
        for(i in b.points.indices)if(b.labels[i] in avoid)protect(listOf(b.points[i]),b.labels[i])
    }
    val out=Sheet(Finish.QUILT)
    out.bedding=choice.source
    out.quiltMap=grid
    if(selected.size>2 || masked){
        if(selected.size>choice.surface.size)out.bedding="MERGED"
        out.seamCells=grid.quilt(out)
        if(out.count==0)return null
    }else {
        grid.quilt(out,outlineOnly=true)
        for(f in choice.surface)for(p in listOf(f.a,f.b,f.c)){
            out.positions.add(p.copy(y=grid.level+.009f))
            out.uv.add(TileUV(p.x/.84f,p.z/.84f))
        }
        out.area=choice.area
    }
    if(out.area<.12f)return null
    out.regions.add(Region(0,out.positions.size,0f,0f,out.positions.map { it.y }.average().toFloat()))
    return out
}

// A cream edge, running stitch and small woven eight-point snowflakes, scaled in metres.
internal fun stitch(base:Int,x:Int,y:Int,w:Int,h:Int,scale:Float,outline:Float?=null):Int {
    val edge=outline ?: (min(min(x,w-x-1),min(y,h-y-1))/scale)
    if(edge<.023f)return 0x492430
    if(edge<.043f || edge in .102f.. .115f)return 0xe2b878
    if(edge<.101f)return if(((x+y)/scale*38).toInt()%2==0)0x466054 else 0x354d49
    val u=abs(x/scale%.31f-.155f)
    val v=abs(y/scale%.31f-.155f)
    if(max(u,v)<.053f && (min(u,v)<.005f || max(u,v)<.037f && abs(u-v)<.006f ||
        abs(u+v-.047f)<.005f && min(u,v)<.016f))return 0xe5c599
    return base
}
