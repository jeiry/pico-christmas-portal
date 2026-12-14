package com.christmasportal.snowdoor.content

import kotlin.math.*

internal data class RidePose(val p:Point, val tilt:Float,val size:Float)

// Use seconds since the flyby began. Sampling the same time always yields the same pose.
internal fun flyby(t:Float):RidePose? {
    if(t !in -3f..14f) return null
    val edge=max(-t/3f,(t-8f)/6f).coerceIn(0f,1f)
    val fade=edge*edge*(3-2*edge)
    val away=if(t>8f) (t-8f)*(t-8f) else 0f
    val x=7.5f*(t/9f-.5f)-.712f+.225f*away
    val u=t/9f
    val a=u*PI.toFloat()
    return RidePose(Point(x,.56f+.137f*sin(a)+.021f*cos(6*a)+.85f*fade,
        -4.1f+.76f*sin(a)-2.3f*fade),.041f+.054f*cos(a),.272f*(1f-.9999f*fade))
}

internal fun deerHeight(t:Float,index:Int)=.014f+.069f*sin(t*2f*PI.toFloat()/.88f+index*1.36f)

internal fun landing(w:SnowWindow,s:Spot,t:Float,eye:Point=Point(0f,0f,0f)):Point? {
    if(s.kind!=Kind.MINI || t<5.36f)return null
    val u=((t-5.36f)/1.84f).coerceIn(0f,1f)
    val p=u*u*(3f-2f*u)
    val start=Point(w.center.x+.08f*w.nx,w.center.y+w.height*.213f,w.center.z+.08f*w.nz)
    val dest=Point(s.point.x+s.scale*(.12f*cos(s.yaw)+.267f*sin(s.yaw)),s.point.y+.19f*s.scale,
        s.point.z+s.scale*(.267f*cos(s.yaw)-.12f*sin(s.yaw)))
    val point=Point(start.x+(dest.x-start.x)*p,start.y+(dest.y-start.y)*p+.164f*sin(p*PI.toFloat()),
        start.z+(dest.z-start.z)*p)
    // Do not fly the parcel through the viewer if table and window are on opposite sides.
    return point.takeIf { it.distance(eye)>.54f || it.distance(dest)<.18f && it.distance(eye)>.36f || p>=.995f }
}
