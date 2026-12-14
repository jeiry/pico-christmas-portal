package com.christmasportal.snowdoor.content

import kotlin.math.*

internal class StarRecall {
    private var until=-1L
    fun show(ms:Long){until=ms+9000L}
    fun visible(ms:Long,engaged:Boolean):Boolean {
        if(engaged && until>=0L)show(ms)
        return ms<until
    }
}

internal fun Point.span(p:Point)=hypot(distance(p),y-p.y)

// HapParty Rig.IsVictory measures each fingertip against its own knuckle.
// Null means untracked, which must never count as a deliberate release.
internal fun victory(wrist:Point,indexBase:Point,index:Point,middleBase:Point,middle:Point,
                     ringBase:Point,ring:Point,littleBase:Point,little:Point):Boolean? {
    fun ratio(base:Point,tip:Point):Float? {
        val bone=wrist.span(base)
        val reach=wrist.span(tip)
        if(bone !in .030f.. .145f || reach !in .009f.. .275f)return null
        return reach/bone
    }
    val i=ratio(indexBase,index) ?: return null
    val m=ratio(middleBase,middle) ?: return null
    val r=ratio(ringBase,ring) ?: return null
    val l=ratio(littleBase,little) ?: return null
    return i>1.60f && m>1.60f && r<1.35f && l<1.35f && index.span(middle)>.025f
}

internal enum class RecallSignal { NONE, BOTH_V, REFIT }

// One instance survives a rescan, including rejected fits. Only a continuous
// two-hand V may progress from recall to refit. Tracking loss cancels progress
// but cannot rearm a gesture that already fired.
internal class VictoryHold {
    private var lastFrame=-1L
    private var last=-1L
    private var began=-1L
    private var released=-1L
    private var locked=false

    fun interrupt(){
        began=-1L
        released=-1L
    }

    fun progress(now:Long):Int {
        if(began<0 || now-last>160L)return 0
        return ((last-began)/200L).toInt()
    }

    fun update(now:Long,frame:Long,left:Boolean?,right:Boolean?):RecallSignal {
        if(frame==lastFrame)return RecallSignal.NONE
        lastFrame=frame
        if(now-last>160L || now<last)interrupt()
        last=now
        if(left!=true || right!=true){
            began=-1L
            if(left==false && right==false){
                if(released<0L)released=now
                if(now-released>=350L)locked=false
            }else released=-1L
            return RecallSignal.NONE
        }
        released=-1L
        if(began<0L){
            if(locked)return RecallSignal.NONE
            began=now
        }
        if(!locked && now-began>=1000L){
            locked=true
            return RecallSignal.BOTH_V
        }
        if(now-began>=2000L){
            began=-1L
            return RecallSignal.REFIT
        }
        return RecallSignal.NONE
    }
}
