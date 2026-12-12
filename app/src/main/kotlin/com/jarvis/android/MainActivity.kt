package com.jarvis.android

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.jarvis.android.core.CrashReporter
import com.jarvis.android.core.ui.JarvisTheme
import com.jarvis.android.feature.AppRoot
import com.jarvis.android.feature.CrashScreen

class MainActivity : ComponentActivity() {

    private val micPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* Si lo niega, el botón de micrófono avisa que falta el permiso. */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) micPermission.launch(Manifest.permission.RECORD_AUDIO)

        val previousCrash = CrashReporter.read(this)
        setContent {
            JarvisTheme {
                var crash by remember { mutableStateOf(previousCrash) }
                val shown = crash
                if (shown != null) {
                    CrashScreen(
                        report = shown,
                        onContinue = {
                            CrashReporter.clear(this@MainActivity)
                            crash = null
                        },
                    )
                } else {
                    AppRoot()
                }
            }
        }
    }
}
