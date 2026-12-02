package com.fixtech

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.fixtech.di.AppContainer

class FixTechApp : Application(), ImageLoaderFactory {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        container = AppContainer(this)
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .okHttpClient { container.okHttpClient }
            .crossfade(true)
            .respectCacheHeaders(false)
            .build()
    }

    companion object {
        @Volatile
        var instance: FixTechApp? = null
            private set
    }
}
