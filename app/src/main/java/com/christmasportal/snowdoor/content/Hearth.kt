package com.christmasportal.snowdoor.content

import kotlin.math.*

internal fun SnowWindow.front(x:Float,y:Float,z:Float) =
    Point(center.x+nz*x+nx*z,center.y+y,center.z-nx*x+nz*z)

internal const val PORTAL_OFFSET=.021f
internal data class Framing(val yaw:Float,val pitch:Float,val sx:Float,val sy:Float,val sz:Float)

internal fun SnowWindow.framing(eye:Point):Framing {
    val x=across(eye)
    val z=(depth(eye)-PORTAL_OFFSET).coerceAtLeast(.15f)
    val horizontal=hypot(x,z)
    val y=center.y-eye.y
    val k=(height/1.15f).coerceIn(.26f,1.3f)
    val yaw=atan2(x,z)
    val pitch=atan2(y,horizontal)
    return Framing(yaw,pitch,(width/1.5f).coerceIn(k*.76f,k*1.22f)*cos(yaw).coerceAtLeast(.72f),
        k*cos(pitch).coerceAtLeast(.76f),hypot(horizontal,y)/2.3f)
}

internal val SnowWindow.sealScale get()=min(width,height).coerceIn(.68f,1.2f)
internal val SnowWindow.sealPoint get()=front(.09f*width,-.359f*height,PORTAL_OFFSET+.158f*min(width,height))

// Head direction only. Losing tracking or interrupting the gesture discards progress.
// Keep the latch through a state change until the wearer deliberately looks away.
internal fun aimError(head:Head,p:Point):Float{
    val h=arc(atan2(p.x-head.eye.x,head.eye.z-p.z)-head.bearing)
    val v=atan2(p.y-head.eye.y,p.distance(head.eye))-head.pitch
    return hypot(h,v)
}
internal fun sealAngle(w:SnowWindow,head:Head):Float =
    atan2(.098f*w.sealScale,w.sealPoint.distance(head.eye)).coerceIn(.024f,.084f)
internal class LookTrigger {
    var fill=0f
        private set
    private var target=-1
    private var start=0L
    private var last=0L
    private var releasedAt:Long?=null
    private var locked=false
    fun clear(lock:Boolean=false){
        target=-1;fill=0f;releasedAt=null;locked=lock
    }
    fun tick(now:Long,head:Head?,points:List<Point>,enabled:Boolean,radius:Float=.099f):Boolean{
        if(head==null){clear(locked);return false}
        if(now-last>230L)clear(locked)
        last=now
        fun distance(p:Point)=aimError(head,p)
        if(locked){
            if(points.all{ distance(it)>radius*1.67f }){
                val at=releasedAt ?: now.also{releasedAt=it}
                if(now-at>=240L)clear()
            }else releasedAt=null
            return false
        }
        if(!enabled){clear();return false}
        if(target !in points.indices || distance(points[target])>radius*1.38f){
            target=points.indexOfFirst{ distance(it)<radius }
            start=now
        }
        fill=if(target<0)0f else ((now-start)/1500f).coerceIn(0f,1f)
        if(fill<1f)return false
        clear(true)
        return true
    }
}
