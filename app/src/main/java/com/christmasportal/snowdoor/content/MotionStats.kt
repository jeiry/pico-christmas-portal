package com.christmasportal.snowdoor.content

// Animation submissions are distinct from headset compositor FPS. Count the
// intervals between updates so a smooth display cannot hide jerky actors.
internal class MotionStats {
    private var start=-1L
    private var last=-1L
    private var count=0
    private var longest=0L
    private var gaps=0
    fun sample(ns:Long):String?{
        if(start<0){start=ns;last=ns;return null}
        if(ns<=last)return null
        val delta=ns-last
        last=ns
        count++
        if(delta>22_222_223L)gaps++
        longest=maxOf(longest,delta)
        val duration=ns-start
        if(duration<5_000_000_000L)return null
        val hz=(count*1_000_000_000L+duration/2)/duration
        val line="MOTION updatesHz=$hz gapsOver22ms=$gaps maxMs="+(longest/1_000_000L)
        start=ns;count=0;longest=0;gaps=0
        return line
    }
}
