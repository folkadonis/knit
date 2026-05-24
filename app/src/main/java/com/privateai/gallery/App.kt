package com.privateai.gallery

import android.app.Application
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@HiltAndroidApp
class App : Application() {
    private val initScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        // PdfBox-Android needs to load font resources before first use. Doing
        // it on a background thread keeps cold launch snappy; the first PDF
        // import waits if the user is unusually fast.
        initScope.launch { PDFBoxResourceLoader.init(applicationContext) }
    }
}
