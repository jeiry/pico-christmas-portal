package com.christmasportal.snowdoor.content

import com.pico.spatial.tracking.hand.HandJoint.Index
import com.pico.spatial.tracking.hand.HandPinch
import kotlin.math.*
import com.pico.spatial.tracking.hand.HandPose
import com.pico.spatial.tracking.hand.HandTrackingProvider

// Only active while a winter scene is open. Never log or store hand poses.
internal class RecallHands(private val journal:WinterJournal) {
    private var provider:HandTrackingProvider?=null
    private var bothSeen=false
    @Volatile private var sequence=0L
    fun start(){
        if(provider!=null)return
        runCatching {
            val p=HandTrackingProvider()
            provider=p
            // The SDK timestamp is internal. Count frames from its callback so
            // a repeated latestData value cannot stand in for a held pose.
            p.addListener { sequence++ }
            val result=p.start()
            journal.write("HANDS state=$result support="+p.supportState)
        }.onFailure {
            stop()
            journal.write("HANDS unavailable="+it.javaClass.simpleName)
        }
    }
    private var lastPose=-1L
    private var lastGrip=-1L
    private var hold=VictoryHold()
    fun progress(now:Long)=hold.progress(now)
    fun interrupt()=hold.interrupt()
    private fun HandPose.jointPoint(index:Index):Point? {
        val v=handJoints.firstOrNull { it.index==index }?.position ?: return null
        if(!v.x.isFinite() || !v.y.isFinite() || !v.z.isFinite())return null
        return Point(v.x,v.y,v.z)
    }
    private fun HandPose.yes():Boolean? {
        val wrist=jointPoint(Index.WRIST) ?: return null
        val palm=jointPoint(Index.PALM) ?: return null
        if(wrist.span(palm) !in .012f.. .13f)return null
        return victory(wrist,
            jointPoint(Index.INDEX_PROXIMAL) ?: return null,jointPoint(Index.INDEX_TIP) ?: return null,
            jointPoint(Index.MIDDLE_PROXIMAL) ?: return null,jointPoint(Index.MIDDLE_TIP) ?: return null,
            jointPoint(Index.RING_PROXIMAL) ?: return null,jointPoint(Index.RING_TIP) ?: return null,
            jointPoint(Index.LITTLE_PROXIMAL) ?: return null,jointPoint(Index.LITTLE_TIP) ?: return null)
    }
    private fun fingers(hand:HandPose?,pinch:HandPinch?):Fingers? {
        val a=hand?.jointPoint(Index.INDEX_TIP) ?: return null
        val b=hand.jointPoint(Index.THUMB_TIP) ?: return null
        val wrist=hand.jointPoint(Index.WRIST) ?: return null
        val mid=hand.jointPoint(Index.MIDDLE_PROXIMAL) ?: return null
        if(wrist.span(mid) !in .038f.. .142f)return null
        val heading=if(wrist.distance(mid)>.041f) atan2(wrist.x-mid.x,wrist.z-mid.z) else null
        return Fingers(Point((a.x+b.x)/2,(a.y+b.y)/2,(a.z+b.z)/2),a.span(b),
            if(pinch?.isReady==true)pinch.pinchValue else 0f,heading)
    }
    fun grips():HandsFrame?{
        val p=provider ?: return null
        val frame=sequence
        if(lastGrip==frame)return null
        lastGrip=frame
        return runCatching {
            val data=p.latestData
            HandsFrame(fingers(data.left,data.leftPinch),fingers(data.right,data.rightPinch))
        }.getOrNull()
    }
    fun requested(now:Long):RecallSignal {
        val p=provider ?: return RecallSignal.NONE
        val frame=sequence
        if(lastPose==frame)return RecallSignal.NONE
        lastPose=frame
        return runCatching {
            val data=p.latestData
            val left=data.left
            val right=data.right
            if(!bothSeen && left!=null && right!=null){
                bothSeen=true
                journal.write("HANDS both=true")
            }
            hold.update(now,frame,left?.yes(),right?.yes())
        }.getOrElse {
            stop()
            journal.write("HANDS failed="+it.javaClass.simpleName)
            RecallSignal.NONE
        }
    }
    fun stop(){
        runCatching { provider?.stop() }
        provider=null
        bothSeen=false
        hold=VictoryHold()
    }
}
