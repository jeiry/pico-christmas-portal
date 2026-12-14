package com.christmasportal.snowdoor.content

import android.media.AudioAttributes
import android.media.SoundPool
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.PortalComponent
import com.pico.spatial.core.ecs.PortalWorldComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.PortalMaterial
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.gesture.detectSpatialTapGesture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val TAG = "SnowdoorProbe"
private const val CENTER = 1.42f
private const val DOOR_Z = -2.05f

private fun Entity.place(y: Float, z: Float) {
    components.set(TransformComponent().setPosition(Vector3(0f, y, z)))
}

private class Probe {
    var gift: Entity? = null
    var flakes: Entity? = null
    var animation: Job? = null
    var bell = 0
}

@Composable
fun HomeStage() {
    val context = LocalContext.current
    val probe = remember { Probe() }
    val scope = rememberCoroutineScope()
    val sound = remember {
        SoundPool.Builder().setMaxStreams(1).setAudioAttributes(
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        ).build()
    }
    DisposableEffect(sound) {
        runCatching {
            context.assets.openFd("snow/chime.wav").use { probe.bell = sound.load(it, 1) }
        }.onFailure { Log.w(TAG, "Chime unavailable", it) }
        onDispose { probe.animation?.cancel(); sound.release() }
    }

    SpatialView(modifier = Modifier.pointerInput(Unit) {
        detectSpatialTapGesture(context) { tap ->
            val gift = probe.gift ?: return@detectSpatialTapGesture
            val snow = probe.flakes ?: return@detectSpatialTapGesture
            if (tap.targetEntity?.id != gift.id || probe.animation?.isActive == true)
                return@detectSpatialTapGesture
            Log.i(TAG, "GIFT_TAPPED")
            probe.animation = scope.launch {
                if (probe.bell != 0) sound.play(probe.bell, .45f, .45f, 1, 0, 1f)
                val motion = snow.components.get<TransformComponent>() ?: return@launch
                snow.enabled = true
                try {
                    for (step in 0..90) {
                        val t = step / 90f
                        motion.setPosition(Vector3(.085f * t, 1.48f - t, -1.78f + .33f * t))
                        delay(22)
                    }
                } finally {
                    snow.enabled = false
                }
            }
        }
    }) { content, _ ->
        try {
            val scene = Entity.loadSuspend("asset://snow/scene.glb")
            val frame = Entity.loadSuspend("asset://snow/frame.glb")
            val gift = Entity.loadSuspend("asset://snow/gift.glb")
            val snow = Entity.loadSuspend("asset://snow/flakes.glb")
            Log.i(TAG, "GLB_READY scene frame gift flakes")

            val world = Entity().apply {
                place(CENTER, 0f)
                components.set(PortalWorldComponent())
                check(addChild(scene)) { "Portal scene attachment failed" }
            }
            val aperture = Entity().apply {
                place(CENTER, DOOR_Z)
                components.set(ModelComponent(MeshResource.createPlane(1.20f, 1.50f, 0f), PortalMaterial()))
                components.set(PortalComponent(world, true, false, true, false))
            }
            // The gift and the falling flakes are deliberately on the room side in this probe.
            frame.place(CENTER, DOOR_Z)
            gift.place(.82f, -1.85f)
            gift.components.set(CollisionComponent(
                listOf(ShapeResource.createBox(Vector3(.34f, .36f, .30f))),
                PhysicsMaterialResource()
            ))
            gift.components.set(InteractableComponent())
            snow.place(1.48f, -1.78f)
            snow.enabled = false
            listOf(world, aperture, frame, gift, snow).forEach { content.addEntity(it) }
            probe.gift = gift
            probe.flakes = snow
            Log.i(TAG, "PORTAL_READY gift=" + gift.id)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            Log.e(TAG, "PROBE_FAILED", error)
        }
    }
}
