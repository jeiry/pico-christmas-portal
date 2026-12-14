package com.christmasportal.snowdoor.content

import kotlin.math.*

internal data class TopFace(val a:Point,val b:Point,val c:Point,val area:Float,val known:Boolean=true) {
    val centerY get()=(a.y+b.y+c.y)/3
}

// Shared XZ coverage for the visible quilt and the underside of the music box.
// Filled pixels can carry fabric, never weight. Only input triangles count for support.
internal class SupportMap(faces:List<TopFace>) {
    private val x0=faces.minOf { minOf(it.a.x,it.b.x,it.c.x) }
    private val z0=faces.minOf { minOf(it.a.z,it.b.z,it.c.z) }
    private val spanX=faces.maxOf { maxOf(it.a.x,it.b.x,it.c.x) }-x0
    private val spanZ=faces.maxOf { maxOf(it.a.z,it.b.z,it.c.z) }-z0
    private val cell=max(.028f,max(spanX,spanZ)/176f)
    private val w=ceil(spanX/cell).toInt().coerceIn(1,178)
    private val h=ceil(spanZ/cell).toInt().coerceIn(1,178)
    private val measured=FloatArray(w*h){Float.NaN}
    private val blocked=BooleanArray(w*h)
    private val border=IntArray(w*h)
    private fun col(x:Float)=floor((x-x0)/cell).toInt().coerceIn(0,w-1)
    private fun row(z:Float)=floor((z-z0)/cell).toInt().coerceIn(0,h-1)
    private fun x(i:Int)=x0+(i+.5f)*cell
    private fun z(j:Int)=z0+(j+.5f)*cell

    init {
        for(f in faces){
            val a=f.a;val b=f.b;val c=f.c
            val dx=b.x-a.x;val dz=b.z-a.z
            val ex=c.x-a.x;val ez=c.z-a.z
            val det=dx*ez-dz*ex
            if(abs(det)<.000001f)continue
            val l=col(minOf(a.x,b.x,c.x));val r=col(maxOf(a.x,b.x,c.x))
            for(j in row(minOf(a.z,b.z,c.z))..row(maxOf(a.z,b.z,c.z)))for(i in l..r){
                val u=x(i)-a.x;val v=z(j)-a.z
                val s=(u*ez-v*ex)/det;val t=(v*dx-u*dz)/det
                if(s<-.0001f || t<-.0001f || s+t>1.0001f)continue
                val y=a.y+s*(b.y-a.y)+t*(c.y-a.y)
                val k=j*w+i
                if(measured[k].isNaN() || y>measured[k])measured[k]=y
            }
        }
    }

    fun exclude(points:List<Point>) {
        if(points.isEmpty())return
        val l=points.minOf { it.x }-.025f;val r=points.maxOf { it.x }+.025f
        val low=points.minOf { it.z }-.025f;val high=points.maxOf { it.z }+.025f
        if(r<x0 || l>x0+spanX || high<z0 || low>z0+spanZ)return
        for(j in row(low)..row(high))for(i in col(l)..col(r))blocked[j*w+i]=true
    }

    private var rectangular=false
    fun edgeAt(x:Float,z:Float)=if(rectangular)null else (border[row(z)*w+col(x)]-.5f)*cell

    // Heal only short, bracketed seams on the same level. A repair cannot seed another.
    fun quilt(sheet:Sheet,outlineOnly:Boolean=false):Int {
        val visible=BooleanArray(w*h){ !blocked[it] && measured[it].isFinite() }
        var filled=0
        fun join(start:Int,stride:Int,n:Int) {
            var prev= -1
            for(i in 0 until n){
                val k=start+i*stride
                if(blocked[k]){prev= -1;continue}
                if(!measured[k].isFinite())continue
                if(prev>=0 && (i-prev-1)*cell<=.255f &&
                    abs(measured[k]-measured[start+prev*stride])<.085f){
                    for(a in prev+1 until i){
                        val q=start+a*stride
                        if(!visible[q]){visible[q]=true;filled++}
                    }
                }
                prev=i
            }
        }
        for(j in 0 until h)join(j*w,1,w)
        for(i in 0 until w)join(i,w,h)
        // Two narrow seams can cross. At the intersection neither axis has
        // nearby samples. Only heal an enclosed pinhole when all four corners
        // have real, similarly high samples. Never fill a protected cutout.
        val seen=visible.copyOf()
        val queue=IntArray(w*h)
        for(start in visible.indices){
            if(seen[start])continue
            var l=w;var r=0;var a=h;var b=0;var count=0;var cursor=0
            var keep=false
            fun visit(k:Int){
                if(!seen[k]){queue[count++]=k;seen[k]=true}
            }
            visit(start)
            while(cursor<count){
                val k=queue[cursor++];val i=k%w;val j=k/w
                l=min(l,i);r=max(r,i);a=min(a,j);b=max(b,j)
                if(blocked[k] || i==0 || j==0 || i==w-1 || j==h-1)keep=true
                if(i>0)visit(k-1)
                if(i<w-1)visit(k+1)
                if(j>0)visit(k-w)
                if(j<h-1)visit(k+w)
            }
            if(keep || max(r-l+1,b-a+1)*cell>.255f)continue
            var lo=Float.MAX_VALUE;var hi=-Float.MAX_VALUE
            var sides=0
            for(dx in listOf(-1,1))for(dz in listOf(-1,1)){
                val x=if(dx<0)l else r;val z=if(dz<0)a else b
                for(step in 1..3){
                    val u=x+dx*step;val v=z+dz*step
                    if(u !in 0 until w || v !in 0 until h || blocked[v*w+u])break
                    val y=measured[v*w+u]
                    if(y.isFinite()){lo=min(lo,y);hi=max(hi,y);sides++;break}
                }
            }
            if(sides==4 && hi-lo<.085f){
                for(k in 0 until count)visible[queue[k]]=true
                filled+=count
            }
        }
        rectangular=visible.all { it }
        // Distance to the real outline drives the binding, including notches.
        for(k in visible.indices)if(visible[k]){
            border[k]=1+min(if(k%w==0)0 else border[k-1],if(k<w)0 else border[k-w])
        }
        for(k in visible.lastIndex downTo 0)if(visible[k]){
            border[k]=min(border[k],1+min(if(k%w==w-1)0 else border[k+1],if(k+w>=w*h)0 else border[k+w]))
        }
        if(outlineOnly)return filled
        val left=visible.copyOf()
        for(j in 0 until h)for(i in 0 until w){
            if(!left[j*w+i])continue
            var r=i+1
            while(r<w && left[j*w+r])r++
            var b=j+1
            while(b<h && (i until r).all { left[b*w+it] })b++
            for(t in j until b)left.fill(false,t*w+i,t*w+r)
            // Common elevation keeps the top continuous across all co-planar patches.
            fun vertex(u:Int,v:Int){
                val p=Point(x0+u*cell,level+.009f,z0+v*cell)
                sheet.positions.add(p);sheet.uv.add(TileUV(p.x/.84f,p.z/.84f))
            }
            vertex(i,j);vertex(i,b);vertex(r,b)
            vertex(i,j);vertex(r,b);vertex(r,j)
            sheet.area+=(r-i)*(b-j)*cell*cell
        }
        return filled
    }

    val level=measured.filter { it.isFinite() }.sorted().let { it.getOrNull(it.size/2) ?: 0f }

    fun find(cabin:CabinPlacement,source:CabinBase):Spot? {
        val soft=source==CabinBase.BED
        val scales=if(source==CabinBase.FLOOR)listOf(.36f,.28f) else listOf(.30f,.25f,.20f,.18f)
        for(size in scales){
            val radius=.465f*size+cell*.72f
            val n=floor(radius/cell).toInt()
            var best:Spot?=null
            var score=Float.MAX_VALUE
            for(j in n until h-n step 2)for(i in n until w-n step 2){
                val mid=measured[j*w+i]
                if(!mid.isFinite() || blocked[j*w+i])continue
                val target=if(soft)level+.009f else mid
                val p=Point(x(i),target+.001f,z(j))
                val d=p.distance(cabin.eye)
                if(d !in .46f..1.72f)continue
                val rank=abs(d-.78f)+.33f*abs(cabin.angle(p))
                if(rank>=score || !cabin.fits(p,size,source))continue
                var lo=mid;var hi=mid
                var valid=true
                cells@for(v in -n..n)for(u in -n..n){
                    if((u*u+v*v)*cell*cell>radius*radius)continue
                    val k=(j+v)*w+i+u
                    val y=measured[k]
                    if(blocked[k] || !y.isFinite() || soft && abs(y-level)>.026f){
                        valid=false;break@cells
                    }
                    hi=max(hi,y);lo=min(lo,y)
                    if(hi-lo>(if(soft).034f else .015f)){valid=false;break@cells}
                }
                if(!valid)continue
                score=rank
                val at=if(soft)p else p.copy(y=hi+.001f)
                best=Spot(Kind.MINI,"support-"+source.name,at,atan2(cabin.eye.x-p.x,cabin.eye.z-p.z),size,source)
            }
            if(best!=null)return best
        }
        return null
    }
}

// Only explicitly identified tops count. Avoid treating a mattress, a screen
// or arbitrary unlabelled triangles at desk height as a real desk.
internal fun measuredTops(flat:List<Surface>,chunks:List<ScanBlock>,label:String):List<TopFace>{
    val faces=mutableListOf<TopFace>()
    fun add(p:List<Point>,ids:List<Int>,tags:List<String>?){
        for(i in 0 until ids.size-2 step 3){
            if(faces.size>=12000)return
            val ia=ids[i];val ib=ids[i+1];val ic=ids[i+2]
            if(tags!=null && (tags.getOrNull(ia)!=label || tags.getOrNull(ib)!=label || tags.getOrNull(ic)!=label))continue
            val a=p.getOrNull(ia) ?: continue;val b=p.getOrNull(ib) ?: continue;val c=p.getOrNull(ic) ?: continue
            if(!a.y.isFinite() || !b.y.isFinite() || !c.y.isFinite() ||
                !(a.distance()<=7 && b.distance()<=7 && c.distance()<=7))continue
            val dx=b.x-a.x;val dy=b.y-a.y;val dz=b.z-a.z
            val ex=c.x-a.x;val ey=c.y-a.y;val ez=c.z-a.z
            val span=abs(dx*ez-dz*ex)
            if(span<.00005f || hypot(dy*ez-dz*ey,dx*ey-dy*ex)>span*.12f)continue
            faces.add(TopFace(a,b,c,span*.5f))
        }
    }
    for(s in flat)if(s.type==label && s.valid)add(s.points,s.indices,null)
    for(b in chunks)if(label in b.labels)add(b.points,b.indices,b.labels)
    return faces
}
