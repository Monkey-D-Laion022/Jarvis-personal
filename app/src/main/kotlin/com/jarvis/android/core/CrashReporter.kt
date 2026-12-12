package com.jarvis.android.core

import android.content.Context
import android.util.Log
import java.io.File

/**
 * Guarda en un archivo el error que cerró la app, para mostrarlo en el próximo arranque.
 * Sirve para diagnosticar sin PC ni adb.
 */
object CrashReporter {
    private const val FILE_NAME = "ultimo_error.txt"

    fun install(context: Context) {
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                File(appContext.filesDir, FILE_NAME)
                    .writeText(Log.getStackTraceString(error).take(8000))
            }
            previous?.uncaughtException(thread, error)
        }
    }

    fun read(context: Context): String? = runCatching {
        File(context.filesDir, FILE_NAME).takeIf { it.exists() }?.readText()
    }.getOrNull()

    fun clear(context: Context) {
        runCatching { File(context.filesDir, FILE_NAME).delete() }
    }
}
