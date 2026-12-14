package com.christmasportal.snowdoor.content

import android.os.SystemClock
import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import kotlin.math.*

internal class HeadSource {
    private val tracker=HMDTrackingProvider()
    fun start(journal:WinterJournal){
        runCatching { tracker.start() }.onSuccess { journal.write("HEAD state=$it") }
            .onFailure { journal.write("HEAD unavailable") }
    }
    fun read():Head?=runCatching {
        val pose=tracker.latestData.hmdPose
        val p=pose.position;val q=pose.rotation
        headFromPose(Point(p.x,p.y,p.z),q.x,q.y,q.z,q.w)
    }.getOrNull()
    fun stop(){runCatching { tracker.stop() }}
}

internal fun Entity.clickable(x:Float,y:Float,z:Float) {
    components.set(CollisionComponent(listOf(ShapeResource.createBox(Vector3(x,y,z))),PhysicsMaterialResource()))
    components.set(InteractableComponent())
}

internal enum class MailStep { CLOSED, SENT, DELIVERED, OPENING, OPEN, TREE, VALLEY }

internal class ChristmasLetter(private val journal:WinterJournal){
    private lateinit var lid:Entity
    private lateinit var disk:Entity
    private lateinit var table:Entity
    private lateinit var fir:Entity
    private lateinit var stand:Entity
    private lateinit var hatch:Entity
    private lateinit var cap:Entity
    private lateinit var coat:Entity
    private lateinit var home:Entity
    private lateinit var top:Entity
    private lateinit var candle:Entity
    private lateinit var treeLights:Entity
    private lateinit var magic:Entity
    private lateinit var glow:Entity
    private val lights=mutableListOf<Entity>()
    private val walls=mutableListOf<Entity>()
    private var model:PocketMap?=null
    private var gaze=SnowmanGaze()
    private var raised:DiskPose?=null
    private var visible=false
    private var time=0L
    private var heads:(()->Head?)?=null
    var step=MailStep.CLOSED
        private set
    var hint:(String)->Unit={}
    suspend fun load(root:Entity,pivot:Entity,cabin:Entity){
        suspend fun add(name:String,parent:Entity,hide:Boolean=false)=
            Entity.loadSuspend("asset://snow/$name.glb").also { it.enabled=!hide;check(parent.addChild(it)) }
        lid=add("mailroof",cabin,true)
        disk=add("roomdisk",cabin,true)
        table=add("minitable",disk)
        fir=add("minifir",disk)
        stand=add("lampstand",disk)
        hatch=add("miniwindow",disk)
        cap=add("elfhat",disk).apply { local(y=NECK_Y,z=FIGURE_Z) }
        coat=add("elfcoat",disk).apply { local(y=.012f,z=FIGURE_Z) }
        top=add("firststar",disk).apply { clickable(.218f,.21f,.18f) }
        repeat(6){walls.add(add("miniwall",disk,true))}
        glow=add("glint",cabin,true)
        treeLights=add("treelights",root,true)
        magic=add("glint",root,true)
        home=add("glint",pivot,true).apply { local(-.667f,-.206f,-3.08f,sx=.81f,sy=.81f,sz=.81f) }
        candle=add("glint",disk,true)
        for(i in -4..4){
            lights.add(add("glint",pivot,true).apply {
                local(.324f*i+.08f,-.109f+.108f*cos(i*1.71f),-3.91f,sx=.69f,sy=.69f,sz=.69f)
            })
        }
    }
    fun prepare(capture:Capture,head:Head,read:()->Head?){
        reset()
        val s=capture.spots.find { it.kind==Kind.MINI } ?: return
        val w=capture.window ?: return
        val tree=capture.spots.find { it.kind==Kind.TREE }
        val map=PocketMap(w,head.eye,s,tree,capture.plan)
        model=map;heads=read
        val center=map.project(w.center)
        hatch.local(center.x,.003f,center.z+.041f)
        val point=map.furniture(s.point)
        table.enabled=s.base==CabinBase.TABLE
        table.local(point.x,.002f,point.z,angle=s.yaw-w.yaw)
        val pos=tree?.let { map.furniture(it.point) }
            ?: Point(if(point.x>.115f)-.237f else .237f,.003f,-.028f)
        fir.enabled=tree!=null
        fir.local(pos.x,.003f,pos.z)
        stand.enabled=tree==null
        stand.local(pos.x,.002f,pos.z)
        val lampHeight=if(tree==null).256f else .296f
        top.local(pos.x,lampHeight,pos.z)
        candle.local(pos.x,lampHeight,pos.z+.023f,sx=1.12f,sy=1.12f,sz=1.12f)
        journal.write("POCKET walls="+map.walls.size+" target="+(if(tree==null)"LAMP" else "TREE"))
        walls.forEachIndexed { i,wall->
            val edge=map.walls.getOrNull(i)
            wall.enabled=edge!=null
            if(edge!=null){
                val (a,b)=edge
                wall.local((a.x+b.x)*.5f,.002f,(a.z+b.z)*.5f,angle=atan2(a.z-b.z,b.x-a.x),sx=a.distance(b))
            }
        }
        if(tree!=null)treeLights.pose(tree.point,tree.yaw,tree.scale)
        magic.pose(Point(w.center.x+.18f*w.nx,w.center.y+.47f*w.height,w.center.z+.18f*w.nz),w.yaw,1.55f)
        // All moving parts share the cabin origin including the hinge.
        glow.local(y=.488f,z=.047f,sx=.93f,sy=.93f,sz=.93f)
        lid.local(y=.104f,z=-.347f)
    }
    fun reset(){
        if(!::lid.isInitialized)return
        visible=false;model=null;heads=null
        gaze=SnowmanGaze();raised=null
        cap.local(y=NECK_Y,z=FIGURE_Z)
        coat.local(y=.012f,z=FIGURE_Z)
        for(e in listOf(lid,disk,glow,candle,home,magic,treeLights)+lights)e.enabled=false
        step=MailStep.CLOSED
    }
    fun show(){if(model!=null){visible=true;lid.enabled=true;time=SystemClock.elapsedRealtime()}}
    fun isStar(id:Long)=visible && disk.selfEnabled && top.id==id
    fun advance(next:MailStep){
        if(!visible)return
        step=next;time=SystemClock.elapsedRealtime()
        journal.write("LETTER step=$next")
        when(next){
            MailStep.SENT->hint("看向雪窗  ·  圣诞回信正在路上")
            MailStep.DELIVERED->hint("转动小屋或轻捏礼盒拆信")
            MailStep.OPENING->hint("看看小屋里住着谁")
            MailStep.OPEN->hint(if(model?.tree==null)"它在看你  ·  再转一次小屋点灯" else "它在看你  ·  再转一次小屋点亮圣诞树")
            MailStep.TREE->hint("再转一次小屋，给雪谷回信")
            MailStep.VALLEY->hint("圣诞快乐  ·  双手比耶 1 秒召回金星")
            else->{}
        }
    }
    fun tick(now:Long,gripping:Boolean,box:Spot?){
        val map=model ?: return
        if(!visible)return
        val t=(now-time)/1000f
        val flash=(step==MailStep.SENT || step==MailStep.CLOSED && t>1f) &&
            ((t%4f) in .0f..0.24f || (t%4f) in .42f..0.66f)
        val highlight=flash || gripping
        if(glow.selfEnabled!=highlight)glow.enabled=highlight
        val outside=flash || step>=MailStep.TREE
        if(home.selfEnabled!=outside)home.enabled=outside
        if(step<MailStep.OPENING)return
        if(step==MailStep.OPENING){
            val u=(t/1.18f).coerceIn(0f,1f)
            val v=u*u*(3-2*u)
            val h=-.83f*v
            lid.components.get<TransformComponent>()?.setQuaternion(Quat(sin(h),0f,0f,cos(h)))
            if(v>.32f){
                val f=(v-.32f)/.68f
                val pos=diskPose(f)
                raised=pos
                disk.local(y=pos.y,z=pos.z,sx=pos.scale,sy=pos.scale,sz=pos.scale)
                disk.enabled=true
            }
            if(u>=1f)advance(MailStep.OPEN)
        }
        val p=heads?.invoke()
        val pos=raised
        if(p!=null && pos!=null && box!=null && gaze.update(now,p,box,pos)){
            val y=gaze.yaw*.5f;val r=gaze.roll*.5f;val x=gaze.pitch*.5f
            val turn=gaze.bodyYaw*.5f
            coat.components.get<TransformComponent>()?.setQuaternion(Quat(0f,sin(turn),0f,cos(turn)))
            val cy=cos(y);val sy=sin(y);val cr=cos(r);val sr=sin(r);val cx=cos(x);val sx=sin(x)
            cap.components.get<TransformComponent>()?.setQuaternion(Quat(cy*sx*cr+sy*cx*sr,
                sy*cx*cr-cy*sx*sr,cy*cx*sr-sy*sx*cr,cy*cx*cr+sy*sx*sr))
        }
        if(step==MailStep.TREE){
            if(!candle.selfEnabled){
                candle.enabled=true
                treeLights.enabled=map.tree!=null
                magic.enabled=true
            }
        } else if(step==MailStep.VALLEY){
            lights.forEachIndexed { i,e->if(t>=i*.155f && !e.selfEnabled)e.enabled=true }
        }
    }
}
