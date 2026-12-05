package io.milksu.manager.data.system

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import android.net.Uri
import io.milksu.manager.ksuApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Wallpaper system: custom / work / module wallpapers with fixed target sizes and center-crop.
 * Custom wallpapers override the bundled defaults; the module wallpaper can be overridden globally
 * ("all") or per module ("single").
 */
object WallpaperManager {

    enum class Type(val targetWidth: Int, val targetHeight: Int, val defaultAsset: String, val fileName: String) {
        // These dimensions intentionally match the bundled reference images exactly.
        CUSTOM(1086, 1536, "wallpapers/wallpaper_default.jpg", "custom_wallpaper.jpg"),
        WORK(1536, 979, "wallpapers/work_default.jpg", "work_wallpaper.jpg"),
        MODULE(1536, 922, "wallpapers/module_default.jpg", "module_wallpaper.jpg"),
    }

    private val dir: File get() = File(ksuApp.filesDir, "wallpapers")
    private val _revision = MutableStateFlow(0L)
    val revision: StateFlow<Long> = _revision.asStateFlow()
    // A shared bounded cache prevents every module card from decoding another copy of image 3.
    private val bitmapCache = object : LruCache<String, Bitmap>(32 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }

    /** Per-module override directory (single-module wallpaper). */
    private val moduleDir: File get() = File(dir, "modules")

    private fun fileFor(type: Type): File = File(dir, type.fileName)
    private fun fileForModule(moduleId: String): File {
        // Module IDs originate from module.prop, but keep them as a single safe filename.
        val safeId = moduleId.replace(Regex("[^A-Za-z0-9._-]"), "_").take(180)
        return File(moduleDir, "$safeId.jpg")
    }

    private fun ensureDir(): File = dir.also { it.mkdirs() }

    /** Current wallpaper for [type], falling back to the bundled default asset. */
    suspend fun bitmap(type: Type, moduleId: String? = null): Bitmap? = withContext(Dispatchers.IO) {
        val cacheVersion = _revision.value
        val candidates = buildList {
            if (type == Type.MODULE && moduleId != null) add(fileForModule(moduleId))
            add(fileFor(type))
        }
        val fromFile = candidates.firstNotNullOfOrNull { file ->
            file.takeIf { it.isFile }?.let {
                val key = "$cacheVersion:${it.absolutePath}"
                bitmapCache.get(key) ?: runCatching {
                    BitmapFactory.decodeFile(it.absolutePath)?.also { decoded ->
                        bitmapCache.put(key, decoded)
                    }
                }.getOrNull()
            }
        }
        fromFile ?: decodeAsset(type.defaultAsset, cacheVersion)
    }

    private fun decodeAsset(asset: String, cacheVersion: Long): Bitmap? {
        val key = "$cacheVersion:asset:$asset"
        return bitmapCache.get(key) ?: runCatching {
            ksuApp.assets.open(asset).use { BitmapFactory.decodeStream(it) }
                ?.also { bitmapCache.put(key, it) }
        }.getOrNull()
    }

    /** Save [uri] as the wallpaper for [type], center-cropped to the fixed target size. */
    suspend fun set(type: Type, uri: Uri, moduleId: String? = null): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            ensureDir()
            val source = BitmapFactory.decodeStream(ksuApp.contentResolver.openInputStream(uri)) ?: return@runCatching false
            val cropped = centerCrop(source, type.targetWidth, type.targetHeight)
            val target = when {
                type == Type.MODULE && moduleId != null -> fileForModule(moduleId).also { moduleDir.mkdirs() }
                else -> fileFor(type)
            }
            target.outputStream().use { out ->
                cropped.compress(Bitmap.CompressFormat.JPEG, 92, out)
            }
            source.recycle()
            if (cropped !== source) cropped.recycle()
            _revision.value++
            true
        }.getOrDefault(false)
    }

    /** Remove a custom wallpaper so the default is used again. */
    suspend fun reset(type: Type, moduleId: String? = null): Boolean = withContext(Dispatchers.IO) {
        val file = when {
            type == Type.MODULE && moduleId != null -> fileForModule(moduleId)
            else -> fileFor(type)
        }
        val deleted = !file.exists() || file.delete()
        if (deleted) _revision.value++
        deleted
    }

    /** Apply one wallpaper to every module and clear per-module overrides. */
    suspend fun setAllModules(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        val saved = set(Type.MODULE, uri, moduleId = null)
        if (!saved) return@withContext false

        // A global wallpaper must take precedence for every module.
        // Do not report success if stale per-module overrides remain.
        !moduleDir.exists() || moduleDir.deleteRecursively()
    }

    /** Reset the global module wallpaper and every per-module override. */
    suspend fun resetAllModules(): Boolean = withContext(Dispatchers.IO) {
        val globalFile = fileFor(Type.MODULE)
        val hadGlobalFile = globalFile.exists()
        val hadOverrides = moduleDir.exists()

        val globalDeleted = !hadGlobalFile || globalFile.delete()
        val overridesDeleted = !hadOverrides || moduleDir.deleteRecursively()
        val success = globalDeleted && overridesDeleted

        // Refresh cached module backgrounds even if a partial deletion failed.
        if (hadGlobalFile || hadOverrides) _revision.value++
        success
    }

    /** Center-crop [source] to exactly targetWidth x targetHeight. */
    fun centerCrop(source: Bitmap, targetWidth: Int, targetHeight: Int): Bitmap {
        val srcRatio = source.width.toFloat() / source.height.toFloat()
        val dstRatio = targetWidth.toFloat() / targetHeight.toFloat()
        var cropW: Int
        var cropH: Int
        if (srcRatio > dstRatio) {
            cropH = source.height
            cropW = (cropH * dstRatio).toInt()
        } else {
            cropW = source.width
            cropH = (cropW / dstRatio).toInt()
        }
        val left = (source.width - cropW) / 2
        val top = (source.height - cropH) / 2
        val cropped = Bitmap.createBitmap(source, left.coerceAtLeast(0), top.coerceAtLeast(0), cropW, cropH)
        if (cropped.width == targetWidth && cropped.height == targetHeight) return cropped
        return Bitmap.createScaledBitmap(cropped, targetWidth, targetHeight, true).also {
            if (it !== cropped) cropped.recycle()
        }
    }
}
