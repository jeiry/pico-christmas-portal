package com.christmasportal.snowdoor.content

import kotlin.math.*

internal data class Fingers(val point:Point,val gap:Float,val strength:Float,val wrist:Float?=null){
    fun closed()=gap<=.026f || strength>=.84f
    fun open()=gap>=.039f && strength<.55f
}
internal data class HandsFrame(val left:Fingers?,val right:Fingers?)
internal enum class CabinAction { GRAB, TAP, TURN, INSPECT, RECALL, CANCEL }

// One owner for a physical pinch. Native drag/tap events can be delivered
// concurrently with the joint feed. They must never advance the story twice.
internal class CabinTurn(private val site:Spot,private val window:SnowWindow) {
    private var owner=-1
    private var start=0L
    private var last=0L
    private var quietUntil=0L
    private val ready=BooleanArray(2)
    private var origin=0f
    private var bearing=0f
    private var travel=0f
    private var peak=0f
    private var previous:Fingers?=null
    private var crown=false
    var target=site.yaw
        private set
    var yaw=site.yaw
        private set
    val held get()=owner>=0
    val gripping get()=held && !crown
    val nativeDrag get()=owner==2
    fun busy(now:Long)=held || now<quietUntil
    private val center=site.point.copy(y=site.point.y+site.scale*.39f)
    private val crest=window.front(0f,.554f*window.height,PORTAL_OFFSET+.008f+.068f*min(window.width,window.height))
    private fun begin(hand:Int,now:Long,head:Head?,f:Fingers?,frame:Boolean):CabinAction{
        owner=hand;start=now;last=now;origin=target;peak=0f;travel=0f
        bearing=head?.bearing ?: site.yaw
        previous=f;crown=frame
        return CabinAction.GRAB
    }
    private fun change(delta:Float){
        if(!delta.isFinite() || crown)return
        travel+=delta
        peak=max(peak,abs(travel))
        // Keep the first few millimetres of pinch tremor out of the model.
        target=arc(origin+sign(travel)*max(0f,abs(travel)-.05f))
    }
    fun settle(dt:Float):Boolean{
        val left=arc(target-yaw)
        if(abs(left)<.00001f)return false
        yaw=if(abs(left)<.001f)target else arc(yaw+left*(1f-exp(-dt.coerceIn(.001f,.06f)*27f)))
        return true
    }
    fun finish(now:Long,cancel:Boolean=false):CabinAction?{
        if(!held)return null
        val native=nativeDrag
        owner=-1;previous=null;quietUntil=now+300L
        return when {
            cancel -> CabinAction.CANCEL
            crown -> CabinAction.RECALL
            peak>=.39f -> CabinAction.TURN
            peak>=.135f -> CabinAction.INSPECT
            now-start>=1000L -> CabinAction.RECALL
            native -> CabinAction.INSPECT
            else -> CabinAction.TAP
        }
    }
    fun startDrag(now:Long):CabinAction?=if(busy(now))null else begin(2,now,null,null,false)
    fun drag(dx:Float){if(nativeDrag)change(dx*11f)}
    fun tap(now:Long):CabinAction?{
        if(busy(now))return null
        quietUntil=now+300L
        return CabinAction.TAP
    }
    fun input(now:Long,head:Head?,sample:HandsFrame?):CabinAction?{
        if(nativeDrag)return null
        if(held && now-last>180L)return finish(now,true)
        if(sample==null)return null
        for(i in 0..1){
            val f=if(i==0)sample.left else sample.right
            if(f==null){ready[i]=false;continue}
            if(f.open())ready[i]=true
            if(owner==i){
                if(f.open())return finish(now)
                val prev=previous ?: continue
                val dx=f.point.x-prev.point.x
                val dz=f.point.z-prev.point.z
                if(hypot(dx,dz)>.16f || abs(f.point.y-prev.point.y)>.16f)return finish(now,true)
                val twist=if(prev.wrist!=null && f.wrist!=null)arc(f.wrist-prev.wrist) else 0f
                change((dx*cos(bearing)+dz*sin(bearing))*11f+
                    if(abs(twist)<.37f)twist*.72f else 0f)
                previous=f;last=now
                continue
            }
            if(!ready[i] || !f.closed())continue
            ready[i]=false
            if(busy(now) || head==null)continue
            val p=f.point
            val near=p.distance(center)<site.scale*.55f+.073f &&
                p.y in (site.point.y-.046f)..(site.point.y+.87f*site.scale+.095f)
            val error=aimError(head,center)
            val top=aimError(head,crest)
            val remote=error<atan2(.55f*site.scale+.05f,center.distance(head.eye)).coerceIn(.116f,.28f)
            val onFrame=top<.078f && top<error && !near
            if(near || remote || onFrame)return begin(i,now,head,f,onFrame)
        }
        return null
    }
}
