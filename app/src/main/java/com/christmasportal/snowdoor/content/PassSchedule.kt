package com.christmasportal.snowdoor.content

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*
import kotlin.random.Random

// Eight floats per actor, in frame-major order. Position, scale, yaw and roll.
// The same small binary file also drives the offline WebGL window.
internal class Passage(val kind:String,val seconds:Int,val hz:Int,val actors:List<String>,
                       private val base:Int,private val data:FloatArray){
    private val stride=actors.size*8
    fun sample(age:Float,index:Int,out:FloatArray){
        val frame=age.coerceIn(0f,seconds.toFloat())*hz
        val j=min(frame.toInt(),seconds*hz-1)
        val a=base+j*stride+8*index
        val u=frame-j
        for(k in 0..7)out[k]=data[a+k]+(data[a+k+stride]-data[a+k])*u
    }
}
internal fun passages(bytes:ByteArray):List<Passage>{
    val file=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    val n=file.int
    require(n in 1..file.remaining() && (file.remaining()-n)%4==0)
    val lines=ByteArray(n).also { file.get(it) }.decodeToString().trim().lines()
    val values=FloatArray(file.remaining()/4)
    file.asFloatBuffer().get(values)
    var index=0
    val list=lines.map{ line->
        val p=line.split(' ')
        val s=p[1].toInt();val hz=p[2].toInt();val actors=p.drop(3)
        require(s in 1..120 && hz in 1..60 && actors.size<=32)
        Passage(p.first(),s,hz,actors,index,values).also{ index+=(s*hz+1)*8*actors.size }
    }
    require(index==values.size && list.first().kind=="hearth")
    return list
}

// All deadlines are relative to the current window's monotonic start. No events
// are queued during a pause. Each visitor completes before the next one starts.
internal class PassSchedule(clips:List<Passage>,private val rng:Random=Random.Default){
    private val byKind=clips.groupBy { it.kind }
    private val weights=mapOf("train" to 8,"fox" to 4,"lanterns" to 4,"flock" to 4,
        "meteor" to 5,"relay" to 5,"fireflies" to 4,"balloon" to 4,"sleigh" to 4,
        "fireworks" to 1,"plough" to 1)
    private val recent=ArrayDeque<String>()
    private val last=mutableMapOf<String,Long>()
    var current:Passage?=null
        private set
    var age=0f
        private set
    private var due=1100L
    private var started=0L
    var rate=1f
        private set
    fun tick(ms:Long,blocked:Boolean):Boolean{
        val playing=current
        if(playing!=null){
            age=(ms-started)*.001f*rate
            if(age<playing.seconds)return false
            current=null
            due=ms+13000+rng.nextInt(32001)+(if(rng.nextFloat()<.13f)40000 else 0)
        }
        if(blocked || ms<due)return false
        val bag=mutableListOf<String>()
        for((k,w) in weights){
            val gap=when { w==1->1200000L;k=="sleigh"->210000L;else->88000L }
            if(k !in recent && k in byKind && ms-(last[k] ?: -2000000L)>=gap)repeat(w){ bag.add(k) }
        }
        val kind=if(recent.isEmpty())"train" else bag.randomOrNull(rng) ?: return false
        val choices=byKind.getValue(kind)
        current=if(recent.isEmpty())choices.first() else choices.random(rng)
        started=ms;age=0f
        rate=if(kind=="sleigh")1f else .83f+.36f*rng.nextFloat()
        recent.addFirst(kind)
        if(recent.size>3)recent.removeLast()
        last[kind]=ms
        return true
    }
}
