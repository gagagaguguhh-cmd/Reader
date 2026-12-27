package com.example

import android.app.ActivityManager
import android.app.Application
import android.content.ComponentCallbacks2
import android.graphics.Bitmap
import coil.Coil
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File

class ShinigamiApp : Application(), ImageLoaderFactory {

    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // Pre-warm DataStore in parallel with Activity launch to shorten first-frame delay
        appScope.launch {
            runCatching { container.preferencesStore.preferences.first() }
        }
    }

    override fun newImageLoader(): ImageLoader {
        val am = getSystemService(ACTIVITY_SERVICE) as? ActivityManager
        val isLowRam = am?.isLowRamDevice == true
        val memClassMb = am?.largeMemoryClass ?: am?.memoryClass ?: 128
        // Allocate enough RAM to hold the end of the current chapter + preloaded next chapter opening pages
        val memPercent = when {
            isLowRam -> 0.18
            memClassMb >= 256 -> 0.32
            else -> 0.26
        }
        val decodeParallelism = when {
            isLowRam -> 3
            memClassMb >= 256 -> 6
            else -> 4
        }
        return ImageLoader.Builder(this)
            .okHttpClient { container.coilOkHttpClient }
            .memoryCache {
                MemoryCache.Builder(this)
                    // Adaptive RAM cache with RGB_565 keeps nearby strips & preloaded next chapter hot without OOM
                    .maxSizePercent(memPercent)
                    .strongReferencesEnabled(true)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, "coil_image_cache"))
                    .maxSizeBytes(if (isLowRam) 80L * 1024L * 1024L else 140L * 1024L * 1024L)
                    .build()
            }
            .bitmapFactoryMaxParallelism(decodeParallelism)
            .bitmapConfig(Bitmap.Config.RGB_565)
            .allowHardware(true)
            .crossfade(false) // Zero animation lag when scrolling long webtoons & catalog grids
            .respectCacheHeaders(false)
            .build()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            runCatching { Coil.imageLoader(this).memoryCache?.trimMemory(level) }
        }
    }
}
