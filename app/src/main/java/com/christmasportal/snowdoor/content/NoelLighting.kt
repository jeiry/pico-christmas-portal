package com.christmasportal.snowdoor.content

import kotlin.math.*

// One RGB surface per structural finish. Real measured positions determine the
// illumination. No near-coplanar translucent geometry, sorting or grey halos.
internal data class Texels(val width:Int,val height:Int,val pixels:IntArray)
internal data class LitSurface(val tile:Texels,val uv:List<TileUV>)

private class Island(val r:Region,points:List<Point>) {
    private val wall=r.nx!=0f || r.nz!=0f
    fun u(p:Point)=if(wall)p.x*r.nz-p.z*r.nx else p.x
    fun v(p:Point)=if(wall)p.y else p.z
    fun point(u:Float,v:Float)=if(wall)Point(u*r.nz+r.d*r.nx,v,-u*r.nx+r.d*r.nz) else Point(u,r.d,v)
    private val local=points.subList(r.first,r.end)
    val l=local.minOf(::u)
    val top=local.maxOf(::v)
    val width=local.maxOf(::u)-l
    val height=top-local.minOf(::v)
    val ground=r.floor ?: min(0f,top-height)
    var x=0;var y=0
    var cols=0;var rows=0
}

private const val PAD=4
private const val STEP=5
private fun sq(x:Float)=x*x
private fun fall(x:Float)=1f/(1f+x*x)
private fun lobe(x:Float,y:Float)=1f/(1f+x*x+y*y)
private fun channel(v:Float)=v.toInt().coerceIn(0,255)

// Light field sampled every few cm, including warm spill across wall corners,
// contact under the sill, snow reflection and occlusion at the edge of a room.
private fun radiance(kind:Finish,p:Point,margin:Float,spots:List<Spot>,w:SnowWindow?,
                     result:FloatArray,k:Int) {
    var ambient=when(kind){Finish.FLOOR->.60f;Finish.SKY->.54f;else->.71f}
    var heat=.03f
    var blue=.015f
    var shade=1f-.26f*fall(margin/.12f)
    if(kind==Finish.WALL) {
        ambient+=.10f*fall((p.y-1.55f)/.99f)
        heat+=.089f*fall((p.y-2.25f)/.57f)
        shade*=1f-.28f*fall(p.y/.17f)
    }
    if(w!=null) {
        val u=w.across(p)
        val a=abs(u)
        val y=p.y-w.center.y
        val z=w.depth(p)
        val scale=min(w.height,w.width).coerceIn(.63f,1.17f)
        val offset=a-.44f*w.width
        val wick=y+.405f*w.height
        val dist=sq(z-.13f*scale)+sq(offset)
        val pool=1f/(1f+dist/sq(.34f*scale)+sq((wick-.05f)/(.36f*scale)))
        val edge=if(wick<-.10f)fall((wick+.10f)/.094f) else 1f
        heat+=(1.91f*pool+.52f/(1f+dist/sq(.63f*scale)+sq((wick-.13f)/.58f)))*(.38f+.62f*edge)
        blue+=.61f/(1f+sq(u/(w.width*.74f))+sq((y-.18f*w.height)/.62f)+sq(z/.87f))
        if(kind==Finish.WALL && abs(z)<.08f){
            val end=max(0f,a-.58f*w.width)
            val ledge=y+.61f*w.height
            val lintel=y-.58f*w.height
            shade*=1f-.62f*lobe(end/.059f,ledge/.047f)
            shade*=1f-.34f*lobe((a-.582f*w.width)/.039f,max(0f,abs(y)-.49f*w.height)/.06f)
            heat+=.29f*lobe(end/.15f,lintel/.21f)
        }
        if(kind==Finish.FLOOR)heat+=.30f*lobe(u/.8f,(z-.33f)/.57f)
    }
    for(s in spots) {
        val dx=p.x-s.point.x;val dy=p.y-s.point.y;val dz=p.z-s.point.z
        val scale=s.scale.coerceAtLeast(.25f)
        when(s.kind){
            Kind.GARLAND->{
                val x=(dx*cos(s.yaw)-dz*sin(s.yaw))/scale
                val depth=(dx*sin(s.yaw)+dz*cos(s.yaw))/scale
                val y=dy/scale
                val bulbs=.058f+.165f*abs(x)
                val d=sq(max(0f,abs(x)-1f)) + sq(depth-.14f)+sq(y-bulbs)
                heat+=.50f/(1f+d/.11f)+.15f/(1f+d/.45f)
                if(kind==Finish.WALL && abs(depth)<.22f){
                    shade*=1f-.51f*lobe(x/.36f,(y+.074f)/.26f)
                    shade*=1f-.32f*lobe(max(0f,abs(x)-1.12f)/.095f,(y-bulbs+.09f)/.067f)
                }
            }
            Kind.TREE->{
                heat+=.8f/(1f+(sq(dx)+sq(dz)+sq(dy-.53f*scale))/sq(.63f*scale))
                if(kind==Finish.FLOOR)shade*=1f-.78f*lobe(dx/(.37f*scale),dz/(.31f*scale))
            }
            Kind.MINI->{
                heat+=.28f/(1f+(sq(dx)+sq(dz)+sq(dy-.15f))/.22f)
                if((kind==Finish.QUILT || kind==Finish.FLOOR) && abs(dy)<.045f){
                    val radial=hypot(dx,dz)
                    shade*=1f-.60f*fall(max(0f,radial-s.scale*.423f)/.033f)
                }
            }
        }
    }
    val warm=heat/(1f+.26f*heat)
    result[k]=shade*(ambient+.62f*warm+.07f*blue)
    result[k+1]=shade*(ambient*.91f+.26f*warm+.18f*blue)
    result[k+2]=shade*(ambient*.92f+.058f*warm+.38f*blue)
    result[k+3]=shade*(78f*warm+8f*blue)
    result[k+4]=shade*(33f*warm+22f*blue)
    result[k+5]=shade*(7f*warm+45f*blue)
}

internal fun lightSurface(surface:Sheet,tile:Texels,spots:List<Spot>,window:SnowWindow?):LitSurface? {
    if(surface.regions.isEmpty())return null
    val kind=surface.finish
    val islands=surface.regions.map { Island(it,surface.positions) }.sortedByDescending { it.height }
    // Pack by physical size. Reduce texel density in large rooms, never wrap a
    // light pool to a second wall. Keep four duplicated texels around every chart.
    var density=if(kind==Finish.WALL)190f else 126f
    val limit=if(kind==Finish.WALL)1792 else 1088
    var width:Int
    var height:Int
    while(true){
        var x=0;var y=0;var line=0
        width=0
        for(i in islands){
            i.cols=ceil(i.width*density).toInt()+1
            i.rows=ceil(i.height*density).toInt()+1
            if(x+i.cols+2*PAD>limit){y+=line;x=0;line=0}
            i.x=x+PAD;i.y=y+PAD
            line=max(line,i.rows+2*PAD)
            x+=i.cols+2*PAD
            width=max(width,x)
        }
        height=y+line
        if(width<=limit && height<=limit)break
        if(density<12f)return null
        density*=.82f
    }
    val uv=surface.uv.toMutableList()
    val out=IntArray(width*height){0xff000000.toInt()}
    for(i in islands){
        for(n in i.r.first until i.r.end){
            val p=surface.positions[n]
            uv[n]=TileUV((i.x+.5f+(i.u(p)-i.l)*density)/width,
                1f-(i.y+.5f+(i.top-i.v(p))*density)/height)
        }
        val gx=i.cols/STEP+2;val gy=i.rows/STEP+2
        val field=FloatArray(gx*gy*6)
        for(y in 0 until gy)for(x in 0 until gx){
            val a=x*STEP/density;val b=y*STEP/density
            val p=i.point(i.l+a,i.top-b)
            radiance(kind,p,max(0f,min(min(a,b),min(i.width-a,i.height-b))),
                spots,window,field,(y*gx+x)*6)
        }
        val repeat=when(kind){Finish.WALL->1.5f;Finish.SKY->2.4f;Finish.QUILT->.84f;else->1.6f}
        fun wrap(f:Float,n:Int)=((f-floor(f))*n).toInt().coerceIn(0,n-1)
        val column=IntArray(i.cols){ x->wrap((i.l+x/density)/repeat,tile.width) }
        // End the mural in a narrow timber stile, including at a curtain edge.
        val trim=IntArray(i.cols){ x->
            val d=min(x,i.cols-1-x)/density
            if(kind!=Finish.WALL || d>.062f)0 else when {
                d<.011f->0x45251b
                d<.018f->0xad6c39
                d<.047f->0x763f27
                d<.054f->0xcc9255
                else->0x442115
            }
        }
        val band=FloatArray(gx*6)
        for(y in 0 until i.rows){
            val v=i.top-y/density
            // Horizontal repetition only. A low floor and the end texel on
            // either edge must never sample the crown on the opposite side.
            val row=if(kind==Finish.WALL){
                val h=v-i.ground
                val height=i.top-i.ground
                val ty=if(h<=1f || height<2.06f)h/3f else (1f+2f*(h-1f)/(height-1f))/3f
                ((1f-ty)*tile.height).toInt().coerceIn(0,tile.height-1)*tile.width
            }else wrap(-v/repeat,tile.height)*tile.width
            val weight=(y%STEP)/STEP.toFloat()
            val start=y/STEP*gx*6
            for(q in band.indices)band[q]=field[start+q]*(1f-weight)+field[start+q+gx*6]*weight
            val line=(i.y+y)*width+i.x
            for(x in 0 until i.cols){
                val j=x/STEP*6
                val b=(x%STEP)/STEP.toFloat();val a=1f-b
                val rgb=when {
                    trim[x]!=0->trim[x]
                    kind==Finish.QUILT->stitch(tile.pixels[row+column[x]],x,y,i.cols,i.rows,density,
                        surface.quiltMap?.edgeAt(i.l+x/density,v))
                    else->tile.pixels[row+column[x]]
                }
                val red=channel(((rgb shr 16) and 255)*(band[j]*a+band[j+6]*b)+band[j+3]*a+band[j+9]*b)
                val green=channel(((rgb shr 8) and 255)*(band[j+1]*a+band[j+7]*b)+band[j+4]*a+band[j+10]*b)
                val blue=channel((rgb and 255)*(band[j+2]*a+band[j+8]*b)+band[j+5]*a+band[j+11]*b)
                out[line+x]=0xff000000.toInt() or (red shl 16) or (green shl 8) or blue
            }
            out.fill(out[line],line-PAD,line)
            out.fill(out[line+i.cols-1],line+i.cols,line+i.cols+PAD)
        }
        for(z in listOf(0,i.rows-1)){
            val begin=(i.y+z)*width+i.x-PAD
            for(d in 1..PAD)out.copyInto(out,begin+width*(if(z==0)-d else d),begin,begin+i.cols+2*PAD)
        }
    }
    return LitSurface(Texels(width,height,out),uv)
}
