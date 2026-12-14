package com.christmasportal.snowdoor.content

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import kotlin.math.*

internal enum class Cue(val id:String,val gain:Float){
    PINCH("star_pinch",.61f), REVEAL("room_reveal",.59f), RETURN("room_return",.49f),
    RAIL("rail",.31f), WHISTLE("whistle",.24f), BELFRY("belfry",.16f),
    WIND("window_wind",.22f), BELLS("sleigh_bells",.58f), SEND("letter_send",.73f),
    GLIDE("gift_glide",.68f), LAND("gift_land",.83f), OPEN("cottage_open",.77f),
    LAMP("lamp_light",.71f), REPLY("valley_reply",.61f)
}

// Stereo panning around the listener, leaving a little signal in the far ear.
internal fun earLevels(head:Head?, source:Point?, gain:Float):Pair<Float,Float> {
    if(head==null || source==null)return gain to gain
    val a=atan2(source.x-head.eye.x,head.eye.z-source.z)-head.bearing
    val x=.87f*sin(a)
    val k=gain*(.875f+.125f*cos(a))/(1f+.13f*max(0f,head.eye.distance(source)-1f))
    return k*sqrt((1f-x)*.5f) to k*sqrt((1f+x)*.5f)
}

// Project the sleigh into the actual aperture. Its model lives in a separate portal world.
internal fun bellSource(w:SnowWindow,t:Float):Pair<Point,Float>{
    val x=flyby(t)?.p?.x ?: return w.center to 0f
    val u=.49f*w.width*tanh((x+.59f)*.68f)
    val level=min((t+2.5f)/5f,(13.6f-t)/6.8f).coerceIn(0f,1f)
    return Point(w.center.x+w.nz*u,w.center.y+.21f*w.height,w.center.z-w.nx*u) to
        level*level*(3f-2f*level)
}

// One approach cue per passage. Repeated frames or late jumps skip the
// whistle once the engine has reached the foreground.
internal class TrainMix {
    private var sounded=false
    fun whistle(progress:Float):Boolean{
        if(sounded || progress !in .175f.. .29f)return false
        sounded=true
        return true
    }
    fun reset(){sounded=false}
    fun level(x:Float,progress:Float):Float{
        val t=min(progress,1f-progress).times(6f).coerceIn(0f,1f)
        return t*t*(3f-2f*t)*(.10f+.90f*exp(-x*x/395f))
    }
}

internal class WinterSound(private val context:Context,private val journal:WinterJournal) {
    private val attr=AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    private val pool=SoundPool.Builder().setMaxStreams(12).setAudioAttributes(attr).build()
    private val train=TrainMix()
    private val samples=mutableMapOf<Cue,Int>()
    private val ready=mutableSetOf<Int>()
    private val streams=mutableMapOf<Cue,Int>()
    private var music:MediaPlayer?=null
    private var prepared=false
    private var wanted=false
    private var checkAt=0L
    private var position=-1
    private var closed=false
    private var checked=false

    fun load(){
        pool.setOnLoadCompleteListener { _,id,status ->
            if(!closed){
                if(status==0)ready.add(id) else journal.write("SFX_ERROR id=$id status=$status")
                if(ready.size==Cue.entries.size)journal.write("SFX_READY count="+ready.size)
            }
        }
        for(c in Cue.entries)runCatching {
            context.assets.openFd("snow/audio/"+c.id+".wav").use { samples[c]=pool.load(it,1) }
        }.onFailure { journal.write("SFX_ERROR asset="+c.id) }
        val player=MediaPlayer()
        music=player
        runCatching {
            player.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            context.assets.openFd("snow/audio/letter.m4a").use {
                player.setDataSource(it.fileDescriptor,it.startOffset,it.length)
            }
            player.setOnErrorListener { _,what,extra ->
                prepared=false
                journal.write("BGM_ERROR what=$what extra=$extra")
                true
            }
            player.setOnPreparedListener {
                if(!closed){
                    prepared=true
                    it.isLooping=true
                    journal.write("BGM_READY durationMs="+it.duration+" loop="+it.isLooping)
                    if(wanted)startMusic()
                }
            }
            player.prepareAsync()
        }.onFailure { journal.write("BGM_ERROR "+it.javaClass.simpleName) }
    }

    // The player belongs to the foreground session. Reveals and visitor
    // schedules do not own its transport, gain or loop position.
    fun startMusic(){
        if(closed)return
        wanted=true
        if(!prepared)return
        val p=music ?: return
        runCatching {
            if(!p.isPlaying){
                p.isLooping=true
                p.setVolume(.26f,.26f)
                p.start()
                journal.write("BGM_START")
            }
        }.onFailure { journal.write("BGM_ERROR start="+it.javaClass.simpleName) }
    }
    fun maintain(now:Long){
        if(closed || !wanted || !prepared || now<checkAt)return
        checkAt=now+1100
        val p=music ?: return
        runCatching {
            if(!p.isPlaying){
                journal.write("BGM_RESUME")
                startMusic()
                return
            }
            val at=p.currentPosition
            if(at+2000<position)journal.write("BGM_LOOP playing=true")
            if(!checked && at>150){
                checked=true
                journal.write("BGM_CHECK playing=true positionMs=$at loop="+p.isLooping)
            }
            position=at
        }.onFailure { journal.write("BGM_ERROR check="+it.javaClass.simpleName) }
    }

    fun play(c:Cue,head:Head?=null,source:Point?=null,amount:Float=1f){
        if(closed)return
        val id=samples[c]?.takeIf { it in ready } ?: return
        val (l,r)=earLevels(head,source,amount*c.gain)
        val loop=c==Cue.RAIL || c==Cue.WIND || c==Cue.BELLS
        stop(c)
        val stream=pool.play(id,l,r,if(loop) 1 else 2,if(loop) -1 else 0,1f)
        if(stream!=0)streams[c]=stream
        journal.write("SFX "+c.id+" started="+(stream!=0))
    }
    private fun move(c:Cue,head:Head?,p:Point,k:Float=1f){
        val stream=streams[c] ?: return
        val (l,r)=earLevels(head,p,k*c.gain)
        pool.setVolume(stream,l,r)
    }
    fun outside(w:SnowWindow,head:Head?,t:Float,parcel:Point?){
        if(closed)return
        if(Cue.WIND !in streams)play(Cue.WIND,head,w.center)
        move(Cue.WIND,head,w.center)
        val (p,k)=bellSource(w,t)
        if(k>0f){
            if(Cue.BELLS !in streams)play(Cue.BELLS,head,p,k)
            move(Cue.BELLS,head,p,k)
        }else stop(Cue.BELLS)
        if(parcel!=null)move(Cue.GLIDE,head,parcel)
        move(Cue.REPLY,head,w.center)
    }
    fun rail(w:SnowWindow,head:Head?,x:Float,u:Float,speed:Float){
        val amount=train.level(x,u)
        val p=w.front(.46f*w.width*tanh(x*.076f),-.12f*w.height,0f)
        if(Cue.RAIL !in streams){
            play(Cue.RAIL,head,p,amount)
            streams[Cue.RAIL]?.let { pool.setRate(it,speed.coerceIn(.82f,1.20f)) }
        }else move(Cue.RAIL,head,p,amount)
        if(train.whistle(u))play(Cue.WHISTLE,head,p)
        else if(u<.48f)move(Cue.WHISTLE,head,p)
    }
    fun stopRail(){
        train.reset()
        stop(Cue.RAIL)
        stop(Cue.WHISTLE)
    }
    private fun stop(c:Cue){ streams.remove(c)?.let { pool.stop(it) } }
    fun closeWindow(){
        stopRail()
        for(c in Cue.entries)if(c!=Cue.RETURN && c!=Cue.PINCH)stop(c)
    }
    fun pause(){
        if(closed)return
        for(c in Cue.entries)stop(c)
        wanted=false
        if(prepared)runCatching {
            music?.takeIf { it.isPlaying }?.let {
                it.pause()
                journal.write("BGM_PAUSE lifecycle=true positionMs="+it.currentPosition)
            }
        }
    }
    fun release(){
        if(closed)return
        pause()
        closed=true
        pool.setOnLoadCompleteListener(null)
        pool.release()
        music?.release()
        music=null
    }
}
