package com.christmasportal.snowdoor.content

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.*

private fun Sheet.model(mapping:List<TileUV>): MeshModel = MeshModel(
    positions.map { Vector3(it.x,it.y,it.z) },positions.indices.toList(),
    uv0=mapping.map { Vector2(it.u,it.v) }
)

internal class WinterMaterials(private val context: Context) {
    private val diffuse=mutableMapOf<String,Texels>()
    private val atlases=mutableMapOf<Finish,TextureResource>()
    private val tiles = mutableMapOf<String,TextureResource>()
    private val materials = mutableMapOf<Finish,UnlitMaterial>()
    private data class Layer(val kind: Finish, val entity: Entity, val mesh: MeshResource)
    private val layers = mutableListOf<Layer>()

    // A model normally owns its material. Only scan meshes are disposable.
    // Global materials and shared textures live until dispose().
    private fun reusable() = materials.size==Finish.entries.size &&
        materials.values.all { it.valid } && tiles.values.all { it.valid } && atlases.values.all { it.valid }

    private suspend fun load() {
        if (reusable()) return
        dispose()
        for (kind in Finish.entries) {
            val texture = tiles[kind.texture] ?: withContext(NonCancellable) {
                val resource = withContext(Dispatchers.IO) {
                    val bitmap = context.assets.open("snow/${kind.texture}.png").use {
                        BitmapFactory.decodeStream(it,null,BitmapFactory.Options().apply {
                            inPreferredConfig = Bitmap.Config.ARGB_8888
                        })
                    }
                    checkNotNull(bitmap)
                    val pixels=IntArray(bitmap.width*bitmap.height)
                    bitmap.getPixels(pixels,0,bitmap.width,0,0,bitmap.width,bitmap.height)
                    diffuse[kind.texture]=Texels(bitmap.width,bitmap.height,pixels)
                    TextureResource.create(bitmap)
                }
                resource.toGlobal()
                tiles[kind.texture] = resource
                resource
            }
            val material = UnlitMaterial.create(BlendingMode.TRANSPARENT)
            material.toGlobal()
            materials[kind] = material
            material.setBaseColor(when(kind) {
                Finish.WALL, Finish.SKY, Finish.FLOOR, Finish.QUILT -> Color4(1f,1f,1f,1f)
                else -> Color4(.68f,.47f,.34f,1f)
            })
            material.setBaseColorTextureParameter(MaterialTextureParameter(texture))
            material.setCullingMode(MaterialCullingMode.NONE)
            material.setDepthTest(true)
            material.setDepthWrite(true)
            material.setOpacity(0f)
        }
    }

    // No disposable mesh uploads on the critical path. The first real
    // capture and later recasts share the same global materials.
    suspend fun warmUp() = load()

    suspend fun prepare(root: Entity, capture: Capture, journal: WinterJournal) {
        clear()
        load()
        val start=android.os.SystemClock.elapsedRealtime()
        var count=0;var pixels=0
        for (sheet in capture.plan.sheets) {
            val kind=sheet.finish
            val source=diffuse.getValue(kind.texture)
            val (model,lit)=withContext(Dispatchers.Default) {
                val surface=lightSurface(sheet,source,capture.spots,capture.window)
                sheet.model(surface?.uv ?: sheet.uv) to surface?.tile
            }
            withContext(NonCancellable) {
                val material=materials.getValue(kind)
                val texture=if(lit!=null) {
                    count++;pixels+=lit.width*lit.height
                    withContext(Dispatchers.IO) {
                        val bmp=Bitmap.createBitmap(lit.pixels,lit.width,lit.height,Bitmap.Config.ARGB_8888)
                        TextureResource.create(bmp)
                    }.also { it.toGlobal() }
                } else tiles.getValue(kind.texture)
                val old=atlases.remove(kind)
                if(lit!=null)atlases[kind]=texture
                material.setBaseColorTextureParameter(MaterialTextureParameter(texture))
                if(old?.valid==true)old.close()
                val mesh = withContext(Dispatchers.IO) {
                    MeshResource.createWithMeshModel(model,name="Yuletide_"+sheet.finish)
                }
                val layer = Entity()
                layers.add(Layer(sheet.finish,layer,mesh))
                layer.enabled = false
                material.setOpacity(0f)
                layer.components.set(ModelComponent(mesh,material))
                check(root.addChild(layer))
                layer.pose(Point(0f,0f,0f))
            }
            yield()
        }
        journal.write("SURFACE_READY atlases=$count pixels=$pixels ms="+(android.os.SystemClock.elapsedRealtime()-start))
    }

    fun reveal(t: Float) {
        for ((kind,entity) in layers) {
            val offset = when(kind) {
                Finish.FLOOR -> 0f
                Finish.WALL -> .12f
                Finish.WOOD, Finish.FABRIC, Finish.QUILT -> .26f
                Finish.SKY -> .34f
            }
            val x = ((t-offset)/.66f).coerceIn(0f,1f)
            materials.getValue(kind).setOpacity(kind.opacity*x*x*(3-2*x))
            if (entity.selfEnabled != (x>0f)) entity.enabled = x>0f
        }
    }

    fun clear() {
        for (l in layers) {
            l.entity.enabled = false
            l.entity.destroy()
            if (l.mesh.valid) l.mesh.close()
        }
        layers.clear()
    }
    fun dispose() {
        clear()
        materials.values.forEach { if (it.valid) it.close() }
        tiles.values.forEach { if (it.valid) it.close() }
        atlases.values.forEach { if(it.valid)it.close() }
        atlases.clear()
        diffuse.clear()
        materials.clear()
        tiles.clear()
    }
}
