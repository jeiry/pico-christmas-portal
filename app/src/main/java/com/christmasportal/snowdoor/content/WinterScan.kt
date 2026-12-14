package com.christmasportal.snowdoor.content

import android.os.SystemClock
import com.pico.spatial.core.math.Transform
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.sense.base.TrackingState
import com.pico.spatial.sense.mesh.MeshTrackingManager
import com.pico.spatial.sense.plane.PlaneTrackingManager
import kotlinx.coroutines.*

private fun stagePoints(transform: Transform, vertices: List<Vector3>): List<Point> {
    val p = transform.position
    val q = transform.rotation.toQuat()
    return vertices.map { v ->
        val x = 2f*(q.y*v.z - q.z*v.y)
        val y = 2f*(q.z*v.x - q.x*v.z)
        val z = 2f*(q.x*v.y - q.y*v.x)
        Point(p.x+v.x+q.w*x+q.y*z-q.z*y, p.y+v.y+q.w*y+q.z*x-q.x*z,
            p.z+v.z+q.w*z+q.x*y-q.y*x)
    }
}

internal data class Capture(val plan: WinterPlan, val spots: List<Spot>, val ready: Readiness,
    val window: SnowWindow? = null, val patches: Int = 0, val rug:Point? = null)

// The uncut session scan is kept only in memory. Every pinch rebuilds the opening
// from this data so the old wall can close without losing the rest of the room.
internal class RoomMemory(private var flat:List<Surface>,private var chunks:List<ScanBlock>,
                          val ready:Readiness,private val journal:WinterJournal) {
    private suspend fun project(aim:Aim,allow:Boolean)=withContext(Dispatchers.Default) {
        val shell=completeShell(flat,chunks,winterPlan(flat,chunks),allow,aim)
        val w=shell.window
        val cabin=w?.let { CabinPlacement(it,aim.eye,shell.plan,flat,chunks) }
        val spots=layout(flat,window=w,cabin=cabin).filter { w!=null || it.kind!=Kind.MINI }
        Capture(shell.plan,spots,ready,w,shell.patches,floorRug(flat,spots))
    }
    // The first valid frame unlocks the star. Continue acquiring two bounded
    // snapshots while the player looks around. Pinching cancels the wait.
    suspend fun refine()=acquire(2)
    private suspend fun acquire(rounds:Int) {
        val planes=PlaneTrackingManager
        val mesh=MeshTrackingManager
        try {
            withTimeoutOrNull(if(rounds==1)4600L else 7400L) {
                runCatching { planes.start() }
                runCatching { mesh.start() }
                repeat(rounds){ n->
                    delay(if(n==0)1420L else 2100L)
                    val surfaces=if(planes.state==TrackingState.RUNNING)planes.loadAllAnchors() else emptyArray()
                    val blocks=if(mesh.state==TrackingState.RUNNING)mesh.loadAllAnchors() else emptyArray()
                    val next=withContext(Dispatchers.Default){
                        val fresh=surfaces.map { Surface(it.anchorUUID.toString(),it.semantics.name,
                            it.planeOrientation.name,stagePoints(it.transform,it.vertices),it.indices) }.filter { it.valid }
                        val data=blocks.take(180).map {
                            ScanBlock(stagePoints(it.transform,it.vertices),it.indices,it.semantics.map { l->l.name })
                        }
                        (fresh+flat).distinctBy { it.id }.take(192) to
                            (if(data.isNotEmpty())(data+chunks).distinct().take(220) else chunks)
                    }
                    flat=next.first;chunks=next.second
                    journal.write("REFINE planes="+flat.size+" blocks="+chunks.size)
                }
            }
        }catch(e:CancellationException){throw e}
        catch(e:Exception){journal.write("RESCAN_FAILED "+e.javaClass.simpleName)}
        finally {runCatching { planes.stop() };runCatching { mesh.stop() }}
    }
    suspend fun choose(aim:Aim,allow:Boolean,message:(String)->Unit,refresh:Boolean=false):Capture {
        var c=project(aim,allow)
        if(allow && (refresh || c.window==null || c.spots.none { it.kind==Kind.MINI })){
            message(when {
                refresh -> "重新识别房间  ·  请保持朝向"
                c.window==null -> "请继续看向这面墙  ·  正在补扫"
                else -> "正在找平面  ·  请看一下桌面或床面"
            })
            acquire(1)
            c=project(aim,allow)
            journal.write("RESCAN window="+(c.window?.source?:"NONE"))
        }
        val quilt=c.plan.sheets.find { it.finish==Finish.QUILT }
        journal.write("BED plane="+flat.count { it.type=="BED" }+
            " mesh="+chunks.count { "BED" in it.labels }+" source="+(quilt?.bedding?:"NONE")+
            " tris="+(quilt?.count?:0)+" seams="+(quilt?.seamCells?:0))
        journal.write("SHELL patchedCells="+c.patches+" window="+(c.window?.source?:"NONE")+
            " aim="+(if(aim.pinned)"STAR" else "HEAD")+" screens="+flat.count { it.type=="SCREEN" })
        c.window?.let { w ->
            val mini=c.spots.find { it.kind==Kind.MINI }
            val support=mini?.base?.name ?: "NONE"
            journal.write("CABIN_PLACE source=$support sizeCm="+((mini?.scale?:0f)*100).toInt())
            val placement=when {
                w.center.y>aim.eye.y+.08f -> "HIGH"
                w.center.y<aim.eye.y-.22f -> "LOW"
                else -> "LEVEL"
            }
            journal.write("FIT outerCm="+(125*w.width).toInt()+"x"+(125*w.height).toInt()+
                " placement="+placement+" wallPlanes="+(c.plan.sheets.find { it.finish==Finish.WALL }?.regions?.size?:0)+
                " lidTris="+(c.plan.sheets.find { it.finish==Finish.SKY }?.count?:0))
        }
        return c
    }
}

internal suspend fun scanWinter(journal: WinterJournal, guide: (Guide)->Unit): RoomMemory {
    val planes = PlaneTrackingManager
    val mesh = MeshTrackingManager
    val start = SystemClock.elapsedRealtime()
    fun seconds() = ((SystemClock.elapsedRealtime()-start)/1000).toInt()
    var meshOn = false
    var planesOn = false
    var step = 0
    var last = ""
    val seenWindows = mutableMapOf<String,Surface>()
    try {
        while (currentCoroutineContext().isActive) {
            if (step%4==0) {
                if (!planesOn || planes.state!=TrackingState.RUNNING) {
                    planesOn = runCatching { planes.start() }.isSuccess
                }
                if (!meshOn || mesh.state!=TrackingState.RUNNING) {
                    meshOn = runCatching { mesh.start() }.isSuccess
                }
            }
            delay(if (step==0) 500L else 1050L)
            step++
            val surfaces = if (planesOn && planes.state==TrackingState.RUNNING)
                withTimeoutOrNull(1800L) { planes.loadAllAnchors() } else null
            // Let the headset scan first. Don't marshal the entire mesh at display frame rate.
            val blocks = if (seconds()>=3 && meshOn && mesh.state==TrackingState.RUNNING) {
                try { withTimeoutOrNull(2600L) { mesh.loadAllAnchors() } }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { journal.write("MESH_FALLBACK "+e.javaClass.simpleName); null }
            } else null
            var memory:RoomMemory?=null
            val result = withContext(Dispatchers.Default) {
                val current = surfaces.orEmpty().map {
                    Surface(it.anchorUUID.toString(),it.semantics.name,it.planeOrientation.name,
                        stagePoints(it.transform,it.vertices),it.indices)
                }
                for (s in current) {
                    if (s.type=="WINDOW" && s.valid) seenWindows[s.id]=s
                    else if (s.type!="UNKNOWN") seenWindows.remove(s.id)
                }
                val flat = current.filter { it.type!="WINDOW" } + seenWindows.values
                val chunks = blocks.orEmpty().asSequence().sortedBy { it.transform.position.let { v ->
                    v.x*v.x+v.z*v.z
                } }.take(180).map { block ->
                    ScanBlock(stagePoints(block.transform,block.vertices),block.indices,block.semantics.map { it.name })
                }.toList()
                val plan = winterPlan(flat,chunks)
                val state=plan.readiness(seconds())
                if (state==Readiness.SCAN) {
                    Capture(plan,emptyList(),Readiness.SCAN)
                } else {
                    memory=RoomMemory(flat,chunks,state,journal)
                    Capture(plan,emptyList(),state)
                }
            }
            val plan = result.plan
            val status = "SCAN planes=${surfaces?.size ?: 0} blocks=${blocks?.size ?: 0} " +
                "meshLayers=${plan.meshLayers} surfaces="+plan.sheets.joinToString(",") { it.finish.name }+
                " triangles=${plan.triangles} ready=${result.ready}"
            if (status!=last) { journal.write(status); last = status }
            memory?.let { return it }
            guide(plan.guide())
        }
        throw CancellationException()
    } finally {
        if (meshOn) runCatching { mesh.stop() }
        if (planesOn) runCatching { planes.stop() }
        journal.write("SCAN_STOP")
    }
}
