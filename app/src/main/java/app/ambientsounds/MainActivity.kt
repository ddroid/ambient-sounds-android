package app.ambientsounds

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

class AmbientApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Mixer.init(this)
    }
}

class MainActivity : ComponentActivity() {
    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (savedInstanceState == null) Mixer.autoPlayOnOpen()
        setContent { AmbientTheme { AppRoot() } }
    }

    override fun onResume() {
        super.onResume()
        Mixer.ensureService()
    }
}

@Composable
fun AppRoot() {
    var screen by rememberSaveable { mutableStateOf("main") }
    BackHandler(enabled = screen != "main") { screen = "main" }
    AnimatedContent(
        targetState = screen,
        transitionSpec = {
            if (targetState == "settings") {
                (slideInHorizontally { it / 4 } + fadeIn()) togetherWith (slideOutHorizontally { -it / 4 } + fadeOut())
            } else {
                (slideInHorizontally { -it / 4 } + fadeIn()) togetherWith (slideOutHorizontally { it / 4 } + fadeOut())
            }
        },
        label = "screen",
    ) { s ->
        when (s) {
            "settings" -> SettingsScreen(onBack = { screen = "main" })
            else -> MainScreen(onSettings = { screen = "settings" })
        }
    }
}

@Composable
fun AmbientTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> darkColorScheme(
            primary = Color(0xFFA8C8FF), onPrimary = Color(0xFF05305F),
            primaryContainer = Color(0xFF254777), onPrimaryContainer = Color(0xFFD5E3FF),
            background = Color(0xFF111318), surface = Color(0xFF111318),
        )
        else -> lightColorScheme(
            primary = Color(0xFF3F5F90), onPrimary = Color.White,
            primaryContainer = Color(0xFFD5E3FF), onPrimaryContainer = Color(0xFF001B3C),
            background = Color(0xFFF8F9FF), surface = Color(0xFFF8F9FF),
        )
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
