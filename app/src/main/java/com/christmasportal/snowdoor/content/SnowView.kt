package com.christmasportal.snowdoor.content

import android.os.SystemClock
import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.ecs.animation.AnimationPlaybackController
import com.pico.spatial.core.ecs.resource.AnimationResource
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PortalMaterial
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.*
import kotlinx.coroutines.android.awaitFrame
import kotlin.math.*

internal fun Entity.local(x:Float=0f,y:Float=0f,z:Float=0f,angle:Float=0f,
                         sx:Float=1f,sy:Float=1f,sz:Float=1f,roll:Float=0f,pitch:Float=0f) {
    val t=components.get<TransformComponent>() ?: TransformComponent().also { components.set(it) }
    t.setPosition(Vector3(x,y,z))
    t.setQuaternion(if(pitch!=0f) Quat(cos(angle/2)*sin(pitch/2),sin(angle/2)*cos(pitch/2),
        -sin(angle/2)*sin(pitch/2),cos(angle/2)*cos(pitch/2))
        else if(roll!=0f) Quat(sin(angle/2)*sin(roll/2),sin(angle/2)*cos(roll/2),
        cos(angle/2)*sin(roll/2),cos(angle/2)*cos(roll/2))
        else Quat(0f,sin(angle/2),0f,cos(angle/2)))
    t.setScaleVector(Vector3(sx,sy,sz))
}

// Authored glTF skins stay untouched. An outer carrier moves the animated model as a whole.
internal class Actor(val carrier:Entity,val model:Entity,val offset:Float) {
    private var target:Entity?=null
    private var clip:AnimationResource?=null
    private var control:AnimationPlaybackController?=null
    fun prepare(cycles:Int=36):Boolean {
        target=model.findSkeletonRootEntity(true).firstOrNull() ?: model
        val base=model.getAnimationResources().firstOrNull() ?: target?.getAnimationResources()?.firstOrNull()
        clip=base?.repeat(cycles)
        return clip!=null
    }
    fun start():Boolean {
        val c=clip ?: return false
        val entity=target ?: return false
        val controller=control
        if(controller!=null && controller.valid && controller.isPaused()){
            controller.setTime(offset)
            controller.resume()
        } else {
            control=entity.playAnimation(c).also { if(offset>0f)it.setTime(offset) }
        }
        return control?.valid==true
    }
    fun stop(){control?.let { if(it.valid && it.isPlaying())it.pause() }}
}

internal class SnowView private constructor(
    private val mount:Entity,private val aperture:Entity,private val trim:Entity,private val pivot:Entity,
    private val convoy:Entity,private val actors:List<Actor>,private val harness:List<Entity>,
    private val drift:List<Entity>,private val veil:Entity,private val ribbons:Actor,private val smoke:Actor,private val gift:Entity,
    private val candles:List<Entity>,private val pass:Northpass,private val crown:Entity,private val seal:Entity,private val meter:Entity,
    private val journal:WinterJournal,private val letter:ChristmasLetter,private val cabin:Entity
) {
    private val gaze=LookTrigger()
    private var points=emptyList<Point>()
    private var showSealUntil=0L
    private var audio:WinterSound?=null
    private var headPose:(()->Head?)?=null
    private var spec:SnowWindow?=null
    private var miniature:Spot?=null
    private var falling:Job?=null
    private var requested=false
    private var transit=false
    private var control:CabinTurn?=null
    private var grabbedAt=MailStep.CLOSED
    private var lastStep=0L
    var readGrip:(()->HandsFrame?)?=null
    var summon:(()->Unit)?=null
    val holding get()=control?.held==true
    val dragging get()=control?.nativeDrag==true
    fun cabinHit(node:Entity?):Boolean{
        if(control==null || !cabin.enabledInHierarchy)return false
        var current=node
        repeat(10){
            val e=current ?: return false
            if(e.id==cabin.id)return true
            current=e.getParent()
        }
        return false
    }
    private fun action(a:CabinAction?){
        if(a==null)return
        val now=SystemClock.elapsedRealtime()
        if(a==CabinAction.GRAB){
            grabbedAt=letter.step
            gaze.clear(true)
            meter.enabled=false
            journal.write("CABIN grab="+if(dragging)"DRAG" else "HAND")
            return
        }
        journal.write("CABIN action=$a step="+letter.step)
        if(a==CabinAction.RECALL){summon?.invoke();return}
        if(a!=CabinAction.TAP && a!=CabinAction.TURN)return
        // A fresh turn begun while the roof is rising can finish after it opens.
        val openedDuringTurn=grabbedAt==MailStep.OPENING && letter.step==MailStep.OPEN
        if(a==CabinAction.TURN && grabbedAt!=letter.step && !openedDuringTurn)return
        if(now-lastStep<320L)return
        when(letter.step){
            MailStep.VALLEY->summon?.invoke()
            MailStep.SENT->letter.hint("圣诞回信正在路上  ·  可以继续转动小屋")
            else->interact()
        }
    }
    fun startDrag(){action(control?.startDrag(SystemClock.elapsedRealtime()))}
    fun rotate(dx:Float){control?.drag(dx)}
    fun endDrag(cancel:Boolean){
        if(dragging)action(control?.finish(SystemClock.elapsedRealtime(),cancel))
    }
    fun tapHouse(){action(control?.tap(SystemClock.elapsedRealtime()))}
    private fun updateCabin(now:Long,dt:Float,head:Head?){
        val c=control ?: return
        action(c.input(now,head,readGrip?.invoke()))
        if(!c.settle(dt))return
        val s=miniature?.copy(yaw=c.yaw) ?: return
        miniature=s
        cabin.pose(s.point,s.yaw,s.scale)
        if(letter.step==MailStep.DELIVERED){
            val dest=landing(spec ?: return,s,7.21f) ?: return
            gift.pose(dest,s.yaw,s.scale*.64f)
        }
    }

    private var replay=false
    private var waiting=false
    fun place(capture:Capture,head:Head,read:()->Head?,hint:(String)->Unit) {
        hide()
        val window=capture.window
        spec=window
        headPose=read
        miniature=capture.spots.find { it.kind==Kind.MINI }
        letter.hint=hint
        letter.prepare(capture,head,read)
        val w=window ?: return
        control=miniature?.let { CabinTurn(it,w) }
        mount.pose(w.front(0f,0f,PORTAL_OFFSET),w.yaw)
        aperture.local(sx=w.width,sy=w.height)
        trim.local(z=.008f,sx=w.width,sy=w.height,sz=min(w.width,w.height))
        // Align the horizon once, including when the selected wall is above eye level.
        val framing=w.framing(head.eye)
        pivot.local(angle=framing.yaw,pitch=framing.pitch,
            sx=framing.sx,sy=framing.sy,sz=framing.sz)
        drift.forEachIndexed { i,layer ->
            val size=if(i<2)1f else 1.45f
            layer.local(sx=w.width*size,sy=w.height*size,sz=if(i<2).78f else 1.90f)
        }
        seal.local(.09f*w.width,-.359f*w.height,.158f*min(w.width,w.height),
            sx=w.sealScale,sy=w.sealScale,sz=w.sealScale)
        meter.enabled=false
        points=listOf(w.sealPoint)
        snowfall(w,0f)
    }

    private fun snowfall(w:SnowWindow,seconds:Float) {
        candles.forEachIndexed { j,c ->
            val x=if(j%2==0).39f else .47f
            val h=if(j%2==0).067f else .120f
            val u=seconds*(6.15f+.42f*j)+j*1.73f
            val f=1f+.066f*sin(u)+.032f*sin(u*2.38f)+.015f*sin(u*3.71f)
            c.local(if(j<2)-x else x,-.532f+h,.131f,sx=.80f+.20f*f,sy=f,roll=.088f*sin(u*.79f))
        }
        // A gentle drift is independent of the rolling folds in the skinned
        // mesh. It also keeps the light moving if a runtime has no skin support.
        veil.components.get<TransformComponent>()?.setPosition(
            Vector3(.44f*sin(seconds*.37f),.135f*sin(seconds*.47f),0f))
        val clock=seconds-1.42f*sin(.106f*seconds)-4f*sin(.044f*seconds)
        // Two adjacent copies tile vertically. At the wrap point their positions coincide.
        drift.forEachIndexed { i,layer ->
            val near=i<2
            val size=if(near)1f else 1.45f
            val phase=clock/(if(near)6.9f else 11.7f)%1f
            layer.components.get<TransformComponent>()?.setPosition(Vector3(
                .105f*sin(phase*2f*PI.toFloat()+i-i%2),w.height*size*((i%2-phase)*2-1),
                if(near)-.23f else -1.13f))
        }
    }

    fun look(now:Long,head:Head?,enabled:Boolean){
        if(falling?.isActive!=true || miniature==null)return
        val available=letter.step==MailStep.CLOSED || letter.step==MailStep.DELIVERED ||
            letter.step==MailStep.OPEN || letter.step==MailStep.TREE
        val w=spec ?: return
        val radius=if(head==null).044f else sealAngle(w,head)
        // After the invitation, the whole valley is free of UI. Lowering the head
        // to the sill reveals the envelope before its narrower dwell zone arms.
        if(head!=null&&points.any{ aimError(head,it)<radius*1.6f })showSealUntil=now+2600L
        val visible=available && (now<showSealUntil || letter.step!=MailStep.CLOSED)
        if(seal.selfEnabled!=visible)seal.enabled=visible
        val fire=gaze.tick(now,head,points,visible && enabled && !holding,radius)
        val progress=gaze.fill
        if(meter.selfEnabled!=(progress>0))meter.enabled=progress>0
        if(progress>0)meter.local(-.074f,-.087f,.008f,sx=progress)
        if(fire){
            journal.write("LOOK_CONFIRM step="+letter.step)
            interact()
        }
    }

    fun recallHit(id:Long)=id==crown.id && mount.enabledInHierarchy

    fun hit(id:Long):Boolean {
        if(id!=gift.id && id!=seal.id && !letter.isStar(id))return false
        if(replay && id==gift.id){replay=false;gift.enabled=false;return true}
        tapHouse()
        return true
    }
    fun interact(){
        if(falling?.isActive!=true || miniature==null)return
        val now=SystemClock.elapsedRealtime()
        if(now-lastStep<320L)return
        lastStep=now
        when(letter.step){
            MailStep.CLOSED->{
                requested=true
                letter.advance(MailStep.SENT)
                journal.write("DELIVERY_REQUEST")
            }
            MailStep.DELIVERED->{
                gift.enabled=false
                letter.advance(MailStep.OPENING)
            }
            MailStep.OPEN->letter.advance(MailStep.TREE)
            MailStep.TREE->letter.advance(MailStep.VALLEY)
            else->return
        }
        gaze.clear(true)
        meter.enabled=false
        val cue=when(letter.step){
            MailStep.SENT->Cue.SEND
            MailStep.OPENING->Cue.OPEN
            MailStep.TREE->Cue.LAMP
            MailStep.VALLEY->Cue.REPLY
            else->return
        }
        audio?.play(cue,headPose?.invoke(),if(cue==Cue.REPLY)spec?.center else miniature?.point)
    }
    val canReplay get()=replay
    fun removeReplay(){if(replay){replay=false;gift.enabled=false}}

    private fun halt() {
        if(transit)actors.forEach { a->runCatching { a.stop() } }
        transit=false
        convoy.enabled=false
    }

    private fun animate(t:Float) {
        val pose=flyby(t)
        if (pose==null) {
            if(transit){halt();journal.write("FLIGHT_OUT distant=true")}
            return
        }
        if(!transit){
            transit=true
            convoy.enabled=true
            val n=actors.count { a->runCatching { a.start() }.getOrDefault(false) }
            journal.write("FLIGHT_ON controllers=$n")
        }
        convoy.local(pose.p.x,pose.p.y,pose.p.z,sx=pose.size,sy=pose.size,sz=pose.size,roll=pose.tilt)
        var x=.76f;var y=.206f
        for(i in 0..2){
            val nextX=2.13f+1.871f*i
            val nextY=deerHeight(t,i)
            actors[i+1].carrier.components.get<TransformComponent>()?.setPosition(Vector3(nextX,nextY,0f))
            val dx=nextX+.07f-x;val dy=nextY+.142f-y
            harness[i].local(x,y,0f,sx=hypot(dx,dy),roll=atan2(dy,dx))
            x=nextX+.32f;y=nextY+.19f
        }
    }

    fun show(scope:CoroutineScope,mix:WinterSound):Boolean {
        val w=spec ?: return false
        mount.enabled=true
        audio=mix
        gaze.clear()
        seal.enabled=miniature!=null
        showSealUntil=SystemClock.elapsedRealtime()+9000L
        pass.reset()
        letter.show()
        falling?.cancel()
        falling=scope.launch {
            val wave=runCatching { ribbons.start() }.getOrDefault(false)
            val breeze=runCatching { smoke.start() }.getOrDefault(false)
            journal.write("AURORA moving=true rig=$wave smoke=$breeze")
            val epoch=SystemClock.elapsedRealtime()
            var soundAt= -100L
            var head:Head?=null
            var previousNs=0L
            val cadence=MotionStats()
            var start=epoch-30000L
            var delivery=false
            var landed=false
            var gliding=false
            while(isActive){
                // Clock animation with the display. Never queue stale frames
                // after a missed refresh or spend another 33 ms asleep.
                val frameNs=awaitFrame()
                val now=SystemClock.elapsedRealtime()
                cadence.sample(frameNs)?.let { journal.write(it) }
                if(requested){
                    requested=false
                    if(now-start>5250L && now-start<=14000L) {
                        // Never teleport a visible sleigh back to its entrance.
                        waiting=true
                        letter.hint("雪橇正在绕回  ·  请看窗外")
                    } else {
                        if(now-start>14000L){start=now+2350L;gliding=false}
                        delivery=true;landed=false;gift.enabled=false
                    }
                }
                if(waiting && now-start>14000L){
                    halt();waiting=false;delivery=true;landed=false;start=now+2350L;gliding=false
                }
                val soundDue=now-soundAt>=33L
                if(soundDue){head=headPose?.invoke();soundAt=now}
                updateCabin(now,if(previousNs==0L).011f else (frameNs-previousNs)*1e-9f,head)
                previousNs=frameNs
                val busy=waiting || (delivery && !landed) || now-start<21000L || letter.step==MailStep.OPENING
                if(pass.tick(now-epoch,busy,mix,head,w)){
                    start=now+3000L;delivery=false;gliding=false
                }
                val t=(now-start)/1000f
                letter.tick(now,control?.gripping==true,miniature)
                var parcel:Point?=null
                snowfall(w,(now-epoch)/1000f)
                animate(t)
                val mini=miniature
                if(delivery && !landed && mini!=null){
                    val destination=landing(w,mini,t,head?.eye ?: defaultHead.eye)
                    if(destination!=null){
                        parcel=destination
                        if(!gliding && t<7.20f){
                            mix.play(Cue.GLIDE,head,destination)
                            gliding=true
                        }
                        val u=((t-5.36f)/1.84f).coerceIn(0f,1f)
                        gift.pose(destination,mini.yaw+(1f-u)*PI.toFloat(),mini.scale*(.64f+.28f*sin(PI.toFloat()*u)))
                        gift.enabled=true
                    }else gift.enabled=false
                    if(t>=7.20f){
                        landed=true;mix.play(Cue.LAND,head,destination);letter.advance(MailStep.DELIVERED)
                        journal.write("DELIVERED visible="+gift.enabledInHierarchy)
                    }
                }
                if(soundDue)mix.outside(w,head,t,parcel)
            }
        }
        return aperture.enabledInHierarchy
    }

    fun hide(leaveGift:Boolean=false){
        falling?.cancel();falling=null
        control=null;lastStep=0L
        runCatching { ribbons.stop() }
        runCatching { smoke.stop() }
        pass.reset()
        gaze.clear()
        audio?.closeWindow();audio=null;headPose=null
        replay=leaveGift && letter.step>=MailStep.OPENING && miniature?.base==CabinBase.TABLE
        halt();requested=false;waiting=false;gift.enabled=replay;mount.enabled=false
        letter.reset()
    }

    companion object {
        suspend fun load(root:Entity,journal:WinterJournal,context:android.content.Context,cabin:Entity):SnowView {
            val mount=Entity().apply { enabled=false }
            try{
                val world=Entity().apply { components.set(PortalWorldComponent()) }
                val pivot=Entity()
                check(world.addChild(pivot))
                suspend fun attach(name:String,parent:Entity)=Entity.loadSuspend("asset://snow/$name.glb")
                    .also { check(parent.addChild(it)) }
                attach("cirque",pivot)
                val clips=withContext(Dispatchers.IO){
                    context.assets.open("snow/trips.bin").use { passages(it.readBytes()) }
                }
                val pass=Northpass.load(pivot,clips,journal)
                val veil=Entity().apply { local() }
                check(pivot.addChild(veil))
                val ribbons=Actor(veil,attach("aurora",veil),0f)
                val smoke=Actor(pivot,attach("stackwind",pivot),0f)
                val skyReady=runCatching { ribbons.prepare(2400) }.getOrDefault(false)
                val smokeReady=runCatching { smoke.prepare(10000) }.getOrDefault(false)
                journal.write("AURORA_READY rig=$skyReady smoke=$smokeReady")
                val convoy=Entity().apply { enabled=false }
                check(pivot.addChild(convoy))
                attach("sleigh",convoy)
                attach("stardust",convoy).local(-.89f,-.44f,0f)
                val actors=List(4){ i->
                    val holder=Entity()
                    check(convoy.addChild(holder))
                    if(i==0)holder.local(.08f,.14f,0f) else holder.local()
                    Actor(holder,attach(if(i==0)"nick" else "reindeer",holder),i*.21f)
                }
                val harness=List(3){attach("harness",convoy)}
                val drift=List(4){attach(if(it<2)"powder" else "crystals",world)}
                val aperture=Entity().apply {
                    components.set(ModelComponent(MeshResource.createPlane(1f,1f,0f),PortalMaterial()))
                    components.set(PortalComponent(world,true,false,true,false))
                }
                check(mount.addChild(world));check(mount.addChild(aperture))
                val trim=attach("sash",mount)
                val candles=List(4){attach("flame",trim)}
                // The existing small star carved into the sash is a fallback
                // when joint tracking isn't available. No extra visible icon.
                val crown=Entity().apply { clickable(.31f,.216f,.156f) }
                check(trim.addChild(crown))
                crown.local(0f,.554f,.068f)
                val seal=attach("waxseal",mount).apply { clickable(.158f,.158f,.05f) }
                val meter=attach("wickbar",seal).apply { enabled=false }
                check(root.addChild(mount))
                val gift=attach("gift",root).apply { enabled=false;clickable(.50f,.48f,.50f) }
                val letter=ChristmasLetter(journal)
                letter.load(root,pivot,cabin)
                val loaded=actors.count { a->runCatching { a.prepare() }.getOrDefault(false) }
                journal.write("RIG_READY clips=$loaded expected=4")
                return SnowView(mount,aperture,trim,pivot,convoy,actors,harness,drift,veil,ribbons,smoke,gift,candles,pass,crown,seal,meter,journal,letter,cabin)
            }catch(e:Exception){
                mount.destroy();throw e
            }
        }
    }
}
