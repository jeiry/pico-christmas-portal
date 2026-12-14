package com.christmasportal.snowdoor.content

import kotlin.math.*

// Coordinates in the lifted disk's local frame. The red hat, face and eyes
// are one glTF mesh pivoted at the neck, with forward along +Z.
internal const val NECK_Y=.16644f
internal const val FIGURE_Z=.056f
internal data class DiskPose(val y:Float,val z:Float,val scale:Float)
internal fun diskPose(f:Float)=DiskPose(.127f+.30f*f,.10f*f,(.08f+.92f*f)*DISK_SCALE)

internal class SnowmanGaze {
    var yaw=0f
        private set
    var pitch=0f
        private set
    var roll=0f
        private set
    // Both models pivot on the same vertical axis. Turn the feet as the
    // house rotates, so the head never twists more than 45° from the coat.
    val bodyYaw get()=yaw-.78f*sin(yaw)
    private var last=-1L

    fun update(now:Long,head:Head,box:Spot,disk:DiskPose):Boolean {
        val c=cos(box.yaw);val s=sin(box.yaw)
        val dx=head.eye.x-box.point.x;val dz=head.eye.z-box.point.z
        val x=c*dx-s*dz
        val z=s*dx+c*dz-box.scale*(disk.z+FIGURE_Z*disk.scale)
        val y=head.eye.y-box.point.y-box.scale*(disk.y+NECK_Y*disk.scale)
        val horizontal=hypot(x,z)
        val distance=hypot(horizontal,y)
        if(!distance.isFinite() || distance<.055f || !head.tilt.isFinite())return false
        val look=if(horizontal<.039f)yaw else atan2(x,z)
        // The pupils sit .074 units above the pivot before the .39 model bake.
        val pupil=.074f*.39f*disk.scale*box.scale
        val lift=atan2(y,horizontal)-asin((pupil/distance).coerceIn(0f,1f))
        val lean=(head.tilt*.74f).coerceIn(-.42f,.42f)
        val blend=if(last<0L)1f else 1f-exp(-.013f*(now-last).coerceIn(0L,70L))
        last=now
        yaw=arc(yaw+arc(look-yaw)*blend)
        pitch+=(-lift.coerceIn(-.50f,1.17f)-pitch)*blend
        roll+=(lean-roll)*blend
        return true
    }
}
