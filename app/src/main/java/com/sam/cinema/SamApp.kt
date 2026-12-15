package com.sam.cinema

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.memory.MemoryCache
import com.sam.cinema.data.Net
import com.sam.cinema.data.Store
import com.sam.cinema.data.Subtitles

class SamApp : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        Subtitles.clearCache(this) // leftovers from a crash, if any
        com.sam.cinema.data.Updater.cleanup(this) // an update APK, once installed (or abandoned)
        com.sam.cinema.data.SearchIndex.ensure(delayMs = 15_000) // after the home screen has settled
    }

    /** Posters are kept in RAM only — no disk cache, so the TV's storage doesn't grow. */
    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .okHttpClient(Net.client)
        .memoryCache { MemoryCache.Builder(this).maxSizePercent(0.12).build() }
        .diskCache(null)
        // Decode at most 2 pictures at once: big JPEGs need temporary memory while decoding.
        .decoderDispatcher(kotlinx.coroutines.Dispatchers.IO.limitedParallelism(2))
        .respectCacheHeaders(false)
        .build()
}
