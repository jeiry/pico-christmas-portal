package com.christmasportal.snowdoor.content

import android.content.pm.PackageManager
import android.util.Log
import android.os.SystemClock
import com.christmasportal.snowdoor.platform.SPACE
import com.christmasportal.snowdoor.platform.HANDS
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import com.pico.spatial.ui.platform.toMeters
import com.pico.spatial.ui.foundation.gesture.detectSpatialDragGesture
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.gesture.detectSpatialTapGesture
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlin.math.*

private const val TAG = "SnowRoom"

private const val ACCESS = "请在应用权限中允许使用空间数据"

// PICO reports anchors in the Stage frame, but TransformComponent is parent-local.
internal fun Entity.pose(p: Point, yaw: Float = 0f, size: Float = 1f) {
    val parent = checkNotNull(getParent()) { "Attach the decoration before placing it" }
    val t = components.get<TransformComponent>() ?: TransformComponent().also { components.set(it) }
    t.setPosition(parent.convertPositionFrom(Vector3(p.x,p.y,p.z),null))
    t.setQuaternion(parent.convertRotationFrom(Quat(0f,sin(yaw/2),0f,cos(yaw/2)),null))
    t.setScaleVector(parent.convertScaleFrom(Vector3(size,size,size),null))
}

private class Prop(val entity: Entity, val kind: Kind) {
    var spot: Spot? = null
    private var verified = false
    private var retries = 0
    fun show(next: Spot?) {
        if (next==spot) return
        spot = next
        verified = false
        retries = 0
        if (next != null) {
            entity.pose(next.point,next.yaw,next.scale)
            Log.i(TAG,"LOCK kind=$kind sector="+sector(next.point))
        }
        entity.enabled = next != null
    }
    fun checkPose() {
        val locked = spot ?: return
        val p = locked.point
        val actual = entity.convertPositionTo(Vector3(0f,0f,0f),null)
        val error = hypot(hypot(actual.x-p.x,actual.z-p.z),actual.y-p.y)
        val good = entity.enabledInHierarchy && error<.025f
        if (!verified || !good) {
            if (retries<3) Log.i(TAG,"POSE kind=$kind enabled="+entity.enabledInHierarchy+
                " within25mm=$good correction=$retries")
            verified = true
        }
        if (!good && retries<3) {
            retries++
            entity.pose(locked.point,locked.yaw,locked.scale)
        }
    }
}

// Directions refer to the initial forward direction, never to the current gaze.
private fun sector(p: Point): String {
    val angle = atan2(p.x,-p.z)
    return when {
        abs(angle)<.65f -> "前方"
        abs(angle)>2.45f -> "身后"
        angle>0 -> "右侧"
        else -> "左侧"
    }
}

private class Decorations {
    val heads=HeadSource()
    val cards=mutableMapOf<Guide,Entity>()
    var step=Guide.LOADING
    private var activeCard: Entity?=null

    fun clearCard(){
        activeCard?.enabled=false
        activeCard=null
    }
    fun showCard(goal:Guide,aim:Aim) {
        val card=cards[goal] ?: return
        if(card!==activeCard)clearCard()
        card.pose(aim.at(1.32f),-aim.bearing)
        if(card!==activeCard || !card.selfEnabled){card.enabled=true;activeCard=card}
    }

    // Keep a quiet, non-interactive star on screen during load and tracking.
    // Recenter only when leaving the central field, not with every head tremor.
    suspend fun guide(journal:WinterJournal,onVisible:()->Unit={}) {
        val start=SystemClock.elapsedRealtime()
        var last:Aim?=null
        var phase:Guide?=null
        var visible=false
        while(currentCoroutineContext().isActive){
            val h=heads.read() ?: defaultHead
            val aim=h.aim().copy(height=h.eye.y+(1.22f*tan(h.pitch.coerceIn(-.47f,.39f))))
            val prev=last
            val a=if(prev==null || abs(arc(aim.bearing-prev.bearing))>.22f ||
                abs(aim.height-prev.height)>.22f || aim.eye.distance(prev.eye)>.23f)aim else prev
            last=a
            val t=(SystemClock.elapsedRealtime()-start)*.001f
            star?.let {
                it.pose(a.copy(height=a.height-.095f+.009f*sin(t*2.5f)).at(1.22f),-a.bearing,.48f+.055f*sin(t*3f))
                if(!it.selfEnabled)it.enabled=true
            }
            showCard(step,a.copy(height=a.height+.125f))
            val lit=star?.enabledInHierarchy==true
            val label=activeCard?.enabledInHierarchy==true
            if(step!=phase || visible!=(lit && label)){
                phase=step
                visible=lit && label
                journal.write("GUIDE phase=$step star=$lit card=$label")
                if(visible)onVisible()
            }
            delay(if(!visible && t>2f)250L else 45L)
        }
    }

    var drag:StarDrag?=null
    var pinned:Aim?=null
    var starAim=defaultHead.aim()
    var summon=false
    var enabledInput=false
    var suppressUntil=0L
    var status:(String)->Unit={}
    val props = mutableListOf<Prop>()
    val taps = Channel<Unit>(Channel.RENDEZVOUS)
    var view: SnowView? = null
    var rug: Entity? = null
    var star: Entity? = null
    var flurry: Entity? = null
    var snow: Entity? = null
    var animation: Job? = null
    fun render(spots: List<Spot>) {
        // Match by ID so that a better-scoring wall never swaps the existing wall entities.
        val spare = spots.toMutableList()
        for (prop in props) {
            val spot = spare.find { it.id==prop.spot?.id && it.kind==prop.spot?.kind }
            if (spot!=null) spare.remove(spot)
            prop.show(spot)
        }
        for (spot in spare) props.firstOrNull { it.spot==null && it.kind==spot.kind }?.show(spot)
    }
    suspend fun burst(spot: Spot) {
        val flakes = snow ?: return
        val wall = spot.kind==Kind.GARLAND
        val radius = if (wall) spot.scale.coerceIn(.55f,1.25f) else spot.scale
        val center = spot.point
        val offset = if (wall) .39f else .16f*radius
        flakes.enabled = true
        try {
            for (step in 0..95) {
                val t = step/95f
                flakes.pose(Point(center.x+sin(spot.yaw)*offset+.08f*radius*sin(t*5),
                    center.y+radius*((if (wall) .05f else 1.02f)-t),center.z+cos(spot.yaw)*offset),
                    spot.yaw,radius*(1f-.95f*max(0f,5*t-4)))
                delay(23)
            }
        } finally { flakes.enabled = false }
    }
}

private suspend fun winterSession(
    root: Entity, decor: Decorations, paint: WinterMaterials, journal: WinterJournal,
    audio: WinterSound, handsAllowed: ()->Boolean, message: (String)->Unit
) {
    val star=checkNotNull(decor.star)
    val snow=checkNotNull(decor.flurry)
    val view=decor.view
    val scope=CoroutineScope(currentCoroutineContext())
    val hands=RecallHands(journal)
    var active:Capture?=null
    var extraScan:Job?=null
    var clearHint=0L
    var currentHint=""
    fun hint(text:String) {
        currentHint=text
        clearHint=SystemClock.elapsedRealtime()+5300L
        message(text)
    }
    suspend fun reveal(capture:Capture,enter:Boolean,recast:Boolean=false) {
        val start=SystemClock.elapsedRealtime()
        val duration=if(recast) 570f else if(enter) 1480f else 860f
        var visible=!enter
        if(enter)snow.enabled=true
        while(true){
            val progress=((SystemClock.elapsedRealtime()-start)/duration).coerceIn(0f,1f)
            val t=if(enter)progress else 1f-progress
            paint.reveal(t)
            if(visible!=(t>=.5f)){
                visible=!visible
                decor.rug?.enabled=visible && capture.rug!=null
                decor.render(if(visible)capture.spots else emptyList())
                if(visible && capture.window!=null){
                    val enabled=view?.show(scope,audio)
                    journal.write("WINDOW_ON enabled=$enabled")
                }else view?.hide(leaveGift=!enter && !recast)
            }
            if(enter)snow.pose(Point(0f,.35f-progress*.94f,0f),progress*.08f)
            if(progress>=1f)break
            delay(22)
        }
        snow.enabled=false
    }
    try {
        decor.status=::hint
        view?.readGrip={
            if(decor.enabledInput && !star.selfEnabled && decor.drag==null && decor.pinned==null)
                hands.grips() else null
        }
        view?.summon={decor.summon=true}
        decor.heads.start(journal)
        message("")
        decor.step=Guide.SCAN
        val memory=coroutineScope {
            val anim=launch(start=CoroutineStart.UNDISPATCHED) { decor.guide(journal) }
            try { scanWinter(journal) { decor.step=it } }
            finally { anim.cancel() }
        }
        decor.clearCard()
        journal.write("READY mode="+memory.ready+" tracking="+(decor.heads.read()!=null))
        extraScan=scope.launch { memory.refine() }
        val ready="面向想开窗的墙  ·  捏金星变装  ·  按住可拖动"
        var first=true
        while(currentCoroutineContext().isActive) {
            val old=active
            val recall=StarRecall()
            decor.summon=false
            var refit:Aim?=null
            var previous:Aim?=null
            val time=SystemClock.elapsedRealtime()
            decor.enabledInput=true
            var lightTick=0L
            var lastProgress=0
            while(true){
                val trackedHead=decor.heads.read()
                val head=trackedHead ?: defaultHead
                val now=SystemClock.elapsedRealtime()
                val opened=old?.window!=null
                val engaged=decor.drag!=null || decor.pinned!=null
                val available=old!=null && !engaged && view?.holding!=true
                val gesture=if(available && trackedHead!=null && !decor.summon)hands.requested(now)
                    else { hands.interrupt();RecallSignal.NONE }
                if(gesture==RecallSignal.REFIT && trackedHead!=null){
                    refit=trackedHead.aim()
                    journal.write("STAR_REFIT source=BOTH_V")
                    break
                }
                if(available && (gesture==RecallSignal.BOTH_V || decor.summon)){
                    recall.show(now)
                    previous=null
                    journal.write("STAR_RECALL source="+if(decor.summon)"TOUCH" else "BOTH_V")
                    hint("轻捏返回  ·  拖动金星再捏可换窗")
                }
                val progress=hands.progress(now)
                if(progress!=lastProgress){
                    lastProgress=progress
                    when(progress){
                        0 -> if(!engaged)message(if(now<clearHint)currentHint else "")
                        in 1..4 -> message("保持双手比耶  ·  召回金星 ${progress*20}%")
                        else -> message("金星已召回  ·  松手保留，继续保持重开 ${progress*10}%")
                    }
                }
                decor.summon=false
                val display=!opened || recall.visible(now,engaged)
                val candidate=decor.drag?.update(head) ?: decor.pinned ?: head.aim()
                val last=previous
                if(!display){
                    if(star.selfEnabled){
                        star.enabled=false
                        journal.write("STAR_HIDDEN idle=true")
                    }
                    previous=null
                }else if(last==null || candidate.pinned || last.pinned ||
                    abs(arc(candidate.bearing-last.bearing))>(if(old!=null).40f else .30f) || candidate.eye.distance(last.eye)>.34f ||
                    abs(candidate.eye.y-last.eye.y)>.24f){
                    if(last!=candidate){
                        previous=candidate
                        val height=when {
                            candidate.pinned -> candidate.height
                            opened -> (head.eye.y+1.22f*tan(head.pitch.coerceIn(-.58f,.45f))-.10f).coerceIn(.45f,2.22f)
                            else -> candidate.height-.16f
                        }
                        val shown=candidate.copy(height=height)
                        decor.starAim=shown
                        star.pose(shown.at(1.22f),-shown.bearing,if(old==null)1f else .84f)
                        if(last==null)star.enabled=true
                        if(first && decor.drag==null && !candidate.pinned) {
                            decor.showCard(Guide.READY,shown.copy(height=shown.height+.306f))
                            if(last==null)journal.write("GUIDE phase=READY star="+star.enabledInHierarchy)
                        }
                    }
                }
                if(first && (decor.drag!=null || candidate.pinned || now-time>9000L)){
                    first=false
                    decor.clearCard()
                }
                if(old?.window!=null && now-lightTick>=68L){
                    lightTick=now
                    view?.look(now,trackedHead,!display && progress==0 && now-time>1200L)
                }
                audio.maintain(now)
                if(now-time>6000L && view?.canReplay==true)view.removeReplay()
                if(progress==0 && clearHint!=0L && now>=clearHint && decor.pinned==null){
                    message(if(old==null)ready else "")
                    clearHint=0
                }
                if(withTimeoutOrNull(42L){decor.taps.receive()}!=null)break
            }
            first=false
            decor.clearCard()
            decor.enabledInput=false
            star.enabled=false
            val tracked=decor.heads.read()
            val head=tracked ?: defaultHead
            val pinned=decor.pinned
            val aim=refit ?: pinned ?: head.aim()
            decor.pinned=null
            clearHint=0
            message("")
            decor.animation?.cancelAndJoin()
            audio.play(Cue.PINCH)
            if(old!=null && pinned==null && refit==null) {
                hands.stop()
                journal.write("GESTURE return")
                audio.play(Cue.RETURN)
                reveal(old,false)
                paint.clear()
                active=null
                journal.write("WINTER_OFF")
                message(if(view?.canReplay==true)"回信还在桌上  ·  点礼盒再来一次" else ready)
                if(view?.canReplay==true)clearHint=SystemClock.elapsedRealtime()+6000L
                continue
            }
            journal.write("GESTURE "+(if(old!=null)"recast" else "transform")+" tracking="+(tracked!=null))
            message("正在给这面墙开雪窗")
            extraScan?.cancelAndJoin();extraScan=null
            val capture=memory.choose(aim,view!=null,::hint,refresh=refit!=null)
            val w=capture.window
            val mini=capture.spots.find { it.kind==Kind.MINI }
            if(old!=null && (w==null || mini==null)){
                hint("保留原窗  ·  换个方向，双手比耶 2 秒重选")
                journal.write("RECAST kept=true")
                continue
            }
            if(old!=null)reveal(old,false,true)
            try {
                paint.prepare(root,capture,journal)
            } catch(e:IllegalArgumentException) {
                journal.write("PREPARE_RETRY "+e.javaClass.simpleName)
                paint.dispose()
                paint.prepare(root,capture,journal)
            }
            message("")
            capture.rug?.let { decor.rug?.pose(it) }
            view?.place(capture,head,decor.heads::read,::hint)
            if(w!=null)journal.write("WINDOW mode="+w.source+" sector="+sector(w.center))
            audio.startMusic()
            audio.play(Cue.REVEAL)
            reveal(capture,true,old!=null)
            decor.props.forEach { it.checkPose() }
            active=capture
            journal.write("WINTER_ON props="+capture.spots.groupingBy { it.kind }.eachCount())
            val allowed=handsAllowed()
            if(allowed)hands.start()
            if(w!=null){
                journal.write("STAR_HIDDEN window=true hands=$allowed")
                val cabinHint=when(mini?.base) {
                    CabinBase.TABLE -> "转动桌上小屋寄信"
                    CabinBase.BED -> "转动床毯上的小屋寄信"
                    CabinBase.FLOOR -> "低头看地板上的小屋  ·  隔空捏转寄信"
                    null -> "未找到平面  ·  看向桌面后重新生成"
                }
                hint(if(allowed)"$cabinHint  ·  双手比耶 1 秒召回金星，2 秒重开"
                    else "$cabinHint  ·  捏窗框顶部的小星星召回金星")
            }else hint("这面墙缺少空位  ·  拖金星再捏重选  ·  轻捏返回")
        }
    } finally {
        extraScan?.cancel()
        decor.enabledInput=false
        decor.pinned=null
        decor.drag=null
        decor.status={}
        view?.readGrip=null
        view?.summon=null
        decor.summon=false
        hands.stop()
        decor.clearCard()
        decor.heads.stop()
        decor.animation?.cancel()
        decor.rug?.enabled=false
        view?.hide()
        audio.pause()
        decor.render(emptyList())
        star.enabled=false
        snow.enabled=false
        paint.clear()
        journal.write("SESSION_END")
    }
}

@Composable
fun RoomStage() {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val decor = remember { Decorations() }
    val journal = remember { WinterJournal(context) }
    val paint = remember { WinterMaterials(context) }
    var notice by remember { mutableStateOf("正在加载雪夜  ·  请稍候") }
    fun allowed() = context.checkSelfPermission(SPACE) == PackageManager.PERMISSION_GRANTED
    val audio = remember { WinterSound(context,journal) }
    DisposableEffect(audio) {
        audio.load()
        onDispose { decor.animation?.cancel(); audio.release() }
    }
    val meters=1.dp.toMeters/LocalDensity.current.density
    SpatialView(modifier = Modifier.pointerInput(meters) {
        detectSpatialDragGesture(context,
            onDragStart={ _,d ->
                if(decor.enabledInput && decor.star?.selfEnabled==true && d.targetEntity!=null && d.targetEntity?.id==decor.star?.id){
                    decor.drag=StarDrag(decor.heads.read() ?: defaultHead,decor.starAim)
                    decor.status("拖动金星，或转向另一面墙")
                }else if(decor.enabledInput && decor.view?.cabinHit(d.targetEntity)==true){
                    decor.view?.startDrag()
                }
            },
            onDragEnd={
                decor.view?.endDrag(false)
                decor.drag?.let {
                    decor.pinned=it.update(decor.heads.read() ?: defaultHead)
                    decor.drag=null
                    decor.suppressUntil=SystemClock.elapsedRealtime()+160
                    decor.status("位置已选  ·  再捏金星生成雪窗")
                    journal.write("STAR_PIN")
                }
            },
            onDragCancel={
                decor.view?.endDrag(true)
                if(decor.drag!=null)decor.suppressUntil=SystemClock.elapsedRealtime()+160
                decor.drag=null
            }
        ){ d ->
            decor.view?.rotate(d.dragAmount.x*meters)
            decor.drag?.update(decor.heads.read() ?: defaultHead,d.dragAmount.x*meters,d.dragAmount.y*meters)
        }
    }.pointerInput(Unit) {
        detectSpatialTapGesture(context) { tap ->
            if(!decor.enabledInput || decor.drag!=null || SystemClock.elapsedRealtime()<decor.suppressUntil)
                return@detectSpatialTapGesture
            val id=tap.targetEntity?.id ?: return@detectSpatialTapGesture
            if(id==decor.star?.id){
                if(decor.star?.selfEnabled==true)decor.taps.trySend(Unit)
                return@detectSpatialTapGesture
            }
            val view=decor.view
            if(view?.recallHit(id)==true){
                decor.summon=true
                return@detectSpatialTapGesture
            }
            if(view?.cabinHit(tap.targetEntity)==true){
                view.tapHouse()
                return@detectSpatialTapGesture
            }
            val replay=view?.canReplay==true
            if(view?.hit(id)==true){
                if(replay)decor.taps.trySend(Unit)
                return@detectSpatialTapGesture
            }
            val hit=decor.props.find { it.entity.id==id }?.spot ?: return@detectSpatialTapGesture
            journal.write("TAP kind="+hit.kind)
            if(hit.kind==Kind.MINI){
                view?.tapHouse()
                return@detectSpatialTapGesture
            }
            if(decor.animation?.isActive==true)return@detectSpatialTapGesture
            audio.play(Cue.LAMP,decor.heads.read(),hit.point)
            decor.animation=scope.launch { decor.burst(hit) }
        }
    }, attachments = {
        AttachmentPanel(id="hint") {
            BasicText(notice,Modifier.background(Color(0xEB103D34),RoundedCornerShape(26.dp))
                .padding(horizontal=26.dp,vertical=14.dp),style=TextStyle(color=Color(0xFFFFE5A9),fontSize=22.sp))
        }
    }) { content, attachments ->
        val root = Entity()
        content.addEntity(root)
        val hint = attachments.entity("hint")?.takeIf { panel ->
            runCatching { root.addChild(panel) }.getOrDefault(false)
        }
        hint?.pose(Point(0f,1.55f,-1.35f))
        fun message(text: String) {
            if (text.isNotEmpty()) {
                notice=text
                val head=decor.heads.read() ?: defaultHead
                val a=head.aim().copy(height=head.eye.y+.19f)
                val pt=a.at(1.52f)
                hint?.pose(pt,-a.bearing)
            }
            hint?.enabled = text.isNotEmpty()
        }
        // Return the SpatialView builder immediately. The first star and captions
        // can render while the much larger scenery and character rigs stream in.
        scope.launch {
          var loading:Job?=null
          try {
            journal.write("BOOT v2.9-cheer permission="+allowed()+" panel="+(hint!=null))
            if(allowed())decor.heads.start(journal)
            message("正在加载雪夜  ·  请稍候")
            decor.star = Entity.loadSuspend("asset://snow/northstar.glb").apply {
                enabled = false
                components.set(CollisionComponent(listOf(ShapeResource.createBox(Vector3(.38f,.38f,.10f))),
                    PhysicsMaterialResource()))
                components.set(InteractableComponent())
                check(root.addChild(this))
            }
            suspend fun card(g:Guide){
                decor.cards[g]=Entity.loadSuspend("asset://snow/guide_"+g.name.lowercase()+".glb").apply {
                    enabled=false
                    check(root.addChild(this))
                }
            }
            val a=(decor.heads.read() ?: defaultHead).aim()
            decor.star?.apply { pose(a.copy(height=a.height-.15f).at(1.22f),-a.bearing,.48f);enabled=true }
            journal.write("GUIDE firstStar="+decor.star?.enabledInHierarchy)
            card(Guide.LOADING)
            // The scene can join the render hierarchy a few frames after loading.
            // Retain the text panel until both 3D elements are actually enabled.
            loading=launch(start=CoroutineStart.UNDISPATCHED) { decor.guide(journal) { message("") } }
            paint.warmUp()
            journal.write("MATERIALS_READY textures=4")
            for(g in Guide.entries)if(g!=Guide.LOADING)card(g)
            decor.flurry = Entity.loadSuspend("asset://snow/flurry.glb").apply {
                enabled = false
                check(root.addChild(this))
            }
            for ((kind,name) in listOf(Kind.MINI to "musicbox", Kind.TREE to "tannenbaum", Kind.GARLAND to "yuletide")) {
                repeat(if (kind==Kind.GARLAND) 4 else 1) {
                    val prop = Entity.loadSuspend("asset://snow/$name.glb")
                    val (size,center) = when (kind) {
                        Kind.GARLAND -> Vector3(2.4f,.82f,.24f) to Vector3(0f,.09f,.12f)
                        Kind.TREE -> Vector3(.84f,1.44f,.84f) to Vector3(0f,.72f,0f)
                        Kind.MINI -> Vector3(1.20f,1.06f,1.15f) to Vector3(0f,.48f,0f)
                    }
                    val shape = ShapeResource.createBox(size).offsetByTranslation(center)
                    prop.components.set(CollisionComponent(listOf(shape), PhysicsMaterialResource()))
                    prop.components.set(InteractableComponent())
                    prop.enabled = false
                    check(root.addChild(prop))
                    decor.props.add(Prop(prop,kind))
                }
            }
            decor.snow = Entity.loadSuspend("asset://snow/flakes.glb").apply {
                enabled = false
                check(root.addChild(this))
            }
            try {
                decor.rug=Entity.loadSuspend("asset://snow/hearthrug.glb").apply {
                    enabled=false
                    check(root.addChild(this))
                }
                decor.view=SnowView.load(root,journal,context,decor.props.first{it.kind==Kind.MINI}.entity)
                journal.write("WINDOW_ASSETS_READY cirque alpine track train candlelight")
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                journal.write("WINDOW_FAILED "+e.javaClass.simpleName)
                Log.e(TAG,"WINDOW_FAILED",e)
            }
            journal.write("ROOM_ASSETS_READY v2.9-cheer")
            // A headset can remain paused after the assets are ready. Leave the
            // guide up until the first actual scan, with no blank handoff.
            owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                loading?.let {
                    it.cancelAndJoin()
                    loading=null
                    decor.heads.stop()
                }
                if(!allowed()){
                    decor.clearCard()
                    decor.star?.enabled=false
                    while(!allowed()){message(ACCESS);delay(500)}
                }
                try {
                    winterSession(root,decor,paint,journal,audio,
                        { context.checkSelfPermission(HANDS)==PackageManager.PERMISSION_GRANTED },::message)
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    val at=e.stackTrace.firstOrNull { it.className.startsWith("com.christmasportal.") }
                    journal.write("TRACK_FAILED "+e.javaClass.simpleName+" at="+at?.let { it.fileName+"#"+it.lineNumber })
                    Log.e(TAG,"TRACK_FAILED",e)
                    message("空间加载中断，请重新打开应用")
                }
            }
          } catch (e: CancellationException) { throw e }
          catch (e: Exception) {
            journal.write("ROOM_LOAD_FAILED "+e.javaClass.simpleName)
            Log.e(TAG,"ROOM_LOAD_FAILED",e)
            message("场景加载失败，请重新打开应用")
          } finally {
            loading?.cancel()
            paint.dispose()
            decor.clearCard()
            decor.star?.enabled=false
            decor.heads.stop()
          }
        }
    }
}
