package com.christmasportal.snowdoor.content

import com.pico.spatial.core.ecs.*
import kotlin.math.*
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3

// The village and the passing visitors never share an actor, even for smoke.
// Instantiate the maximum simultaneous cast once, then only change transforms.
private class Cast(private val slots:Map<String,List<Entity>>,private val gait:Map<Entity,Actor>){
    private val last=Array(32){FloatArray(8)}
    private val state=FloatArray(8)
    private var clip:Passage?=null
    private var actors=emptyList<Entity>()
    fun draw(next:Passage?,age:Float):Float{
        if(next!==clip){
            actors.forEach { runCatching { gait[it]?.stop() };it.enabled=false }
            val used=mutableMapOf<String,Int>()
            actors=next?.actors?.map { name->
                val i=used[name] ?: 0
                used[name]=i+1
                slots.getValue(name)[i]
            } ?: emptyList()
            clip=next
        }
        if(next==null)return 0f
        var lead=0f
        for(i in actors.indices){
            next.sample(age,i,state)
            if(i==0)lead=state[0]
            val o=actors[i]
            val visible=state[3]>.0001f
            val prev=last[i]
            if(o.selfEnabled!=visible){
                o.enabled=visible
                if(visible){
                    prev.fill(Float.NaN)
                    runCatching { gait[o]?.start() }
                }else runCatching { gait[o]?.stop() }
            }
            if(!visible)continue
            // Most trains/visitors keep constant scale, and many lights only
            // pulse. Send only changed channels across the native boundary.
            val t=o.components.get<TransformComponent>()
            if(t==null){
                o.local(state[0],state[1],state[2],state[6],state[3],state[4],state[5],state[7])
            }else{
                if(state[0]!=prev[0] || state[1]!=prev[1] || state[2]!=prev[2])
                    t.setPosition(Vector3(state[0],state[1],state[2]))
                if(state[3]!=prev[3] || state[4]!=prev[4] || state[5]!=prev[5])
                    t.setScaleVector(Vector3(state[3],state[4],state[5]))
                if(state[6]!=prev[6] || state[7]!=prev[7]){
                    val a=state[6]*.5f;val b=state[7]*.5f
                    t.setQuaternion(Quat(sin(a)*sin(b),sin(a)*cos(b),cos(a)*sin(b),cos(a)*cos(b)))
                }
            }
            state.copyInto(prev)
        }
        return lead
    }
}
internal class Northpass private constructor(private val clips:List<Passage>,private val homes:Cast,
    private val visit:Cast,private val journal:WinterJournal){
    private var schedule=PassSchedule(clips)
    private var lastRail=-100L
    private var lastHouse=-100L
    fun reset(){
        visit.draw(null,0f)
        schedule=PassSchedule(clips)
        lastHouse=-100L;lastRail=-100L
    }
    fun tick(ms:Long,blocked:Boolean,mix:WinterSound,head:Head?,w:SnowWindow):Boolean{
        val hearth=clips.first()
        if(ms-lastHouse>=90L){
            homes.draw(hearth,(ms%(1000L*hearth.seconds))*.001f)
            lastHouse=ms
        }
        val start=schedule.tick(ms,blocked)
        val c=schedule.current
        val x=visit.draw(c,schedule.age)
        if(ms-lastRail>=33L){
            if(c?.kind=="train")mix.rail(w,head,x,schedule.age/c.seconds,schedule.rate)
            else mix.stopRail()
            lastRail=ms
        }
        if(!start||c==null)return false
        journal.write("VISITOR "+c.kind+" variant="+clips.indexOf(c))
        if(c.kind=="plough"||c.kind=="fireworks")mix.play(Cue.BELFRY,head,w.center)
        return c.kind=="sleigh"
    }
    companion object {
        suspend fun load(pivot:Entity,clips:List<Passage>,journal:WinterJournal):Northpass{
            val rails=Entity()
            check(pivot.addChild(rails))
            // With bridge, sleepers and coaches under this single transform, a
            // head lean changes their projection identically, including pitch.
            val unit=.170f
            rails.local(z=2.30f,sx=unit*1.5f/(2.30f*1.21f),sy=unit*1.15f/(2.30f*.802f),sz=unit)
            check(rails.addChild(Entity.loadSuspend("asset://snow/snowledge.glb")))
            suspend fun cast(parts:List<Passage>,movable:Boolean):Cast{
                val gait=mutableMapOf<Entity,Actor>()
                val pool=mutableMapOf<String,MutableList<Entity>>()
                for(c in parts){
                    for((name,n) in c.actors.groupingBy { it }.eachCount()){
                        val list=pool.getOrPut(name){mutableListOf()}
                        val parent=if(movable&&(name.startsWith("pass") || name=="snowfox"))rails else pivot
                        while(list.size<n){
                            val model=Entity.loadSuspend("asset://snow/$name.glb")
                            val o=if(name=="snowfox")Entity() else model
                            check(parent.addChild(o))
                            if(o!==model){
                                check(o.addChild(model))
                                val rig=Actor(o,model,.31f*list.size)
                                if(runCatching { rig.prepare(64) }.getOrDefault(false))gait[o]=rig
                            }
                            o.enabled=false
                            list.add(o)
                        }
                    }
                }
                return Cast(pool,gait)
            }
            val houses=cast(clips.take(1),false)
            val actors=cast(clips.drop(1),true)
            journal.write("PASS_READY clips="+clips.size+" visitors="+clips.drop(1).distinctBy { it.kind }.size)
            return Northpass(clips,houses,actors,journal)
        }
    }
}
