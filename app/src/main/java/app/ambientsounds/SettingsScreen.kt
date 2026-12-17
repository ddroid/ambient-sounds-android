@file:OptIn(ExperimentalMaterial3Api::class)

package app.ambientsounds

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.OpenableColumns
import android.provider.Settings as AndroidSettings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.roundToInt

@SuppressLint("BatteryLife")
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val settings by Mixer.settings.collectAsStateWithLifecycle()
    val presets by Mixer.presets.collectAsStateWithLifecycle()
    val custom by Mixer.customSounds.collectAsStateWithLifecycle()
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    var dialog by remember { mutableStateOf<String?>(null) }
    var showSounds by remember { mutableStateOf(false) }

    val pm = ctx.getSystemService(PowerManager::class.java)
    var unrestricted by remember { mutableStateOf(pm.isIgnoringBatteryOptimizations(ctx.packageName)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        unrestricted = pm.isIgnoringBatteryOptimizations(ctx.packageName)
    }

    val addSound = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            Mixer.addCustom(uri.toString(), displayName(ctx, uri))
        }
    }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            runCatching {
                ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(Mixer.exportJson().toByteArray()) }
            }.onSuccess { toast(ctx, "Exported ${presets.size} presets") }
                .onFailure { toast(ctx, "Export failed: ${it.message}") }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                val text = ctx.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
                Mixer.importJson(text)
            }.onSuccess { toast(ctx, "Imported $it presets") }
                .onFailure { toast(ctx, "Not a presets file: ${it.message}") }
        }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                },
                scrollBehavior = scroll,
            )
        },
    ) { pad ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = pad.calculateTopPadding(), bottom = pad.calculateBottomPadding() + 24.dp)) {
            item { Header("Playback") }
            item {
                var v by remember(settings.defaultVolume) { mutableFloatStateOf(settings.defaultVolume.toFloat()) }
                ListItem(
                    leadingContent = { Icon(Icons.Outlined.VolumeUp, null) },
                    headlineContent = { Text("Starting volume") },
                    supportingContent = {
                        Column {
                            Text("Master volume when the app starts: ${(v / 5).roundToInt() * 5}%")
                            Slider(
                                value = v, onValueChange = { v = it }, valueRange = 0f..100f,
                                onValueChangeFinished = { Mixer.updateSettings { it.copy(defaultVolume = (v / 5).roundToInt() * 5) } },
                            )
                        }
                    },
                )
            }
            item {
                Row2(Icons.Outlined.PlayCircle, "Play when the app opens",
                    settings.autoPlayPreset.ifEmpty { "Nothing" }) { dialog = "autoplay" }
            }
            item {
                Row2(Icons.Outlined.TouchApp, "Quick Settings tile",
                    "Tap the tile to toggle: " + settings.tilePreset.ifEmpty { "last mix or first preset" }) { dialog = "tile" }
            }

            item { Header("Sleep timer") }
            item { Row2(Icons.Outlined.Timer, "Default duration", formatMinutes(settings.defaultTimer)) { dialog = "timer" } }
            item {
                Row2(Icons.Outlined.Bedtime, "When the timer ends",
                    if (settings.whenDone == "mute") "Mute" else "Stop sounds") { dialog = "whendone" }
            }
            item {
                ListItem(
                    modifier = Modifier.clickable { Mixer.updateSettings { it.copy(fade = !it.fade) } },
                    leadingContent = { Icon(Icons.Outlined.TrendingDown, null) },
                    headlineContent = { Text("Fade out") },
                    supportingContent = { Text("Lower the volume gradually before the timer ends") },
                    trailingContent = {
                        Switch(checked = settings.fade, onCheckedChange = { c -> Mixer.updateSettings { it.copy(fade = c) } })
                    },
                )
            }
            if (settings.fade) {
                item { Row2(Icons.Outlined.Schedule, "Fade length", "${settings.fadeMinutes} min") { dialog = "fade" } }
            }

            item { Header("Sounds") }
            item {
                Row2(Icons.Outlined.Visibility, "Show or hide sounds",
                    "${Catalog.bundled.size - settings.hidden.size} of ${Catalog.bundled.size} shown") { showSounds = !showSounds }
            }
            if (showSounds) {
                items(Catalog.bundled, key = { "vis_" + it.id }) { s ->
                    ListItem(
                        modifier = Modifier.clickable { Mixer.toggleHidden(s.id) }.padding(start = 16.dp),
                        leadingContent = { Icon(iconFor(s.id), null) },
                        headlineContent = { Text(s.name) },
                        trailingContent = {
                            Switch(checked = s.id !in settings.hidden, onCheckedChange = { Mixer.toggleHidden(s.id) })
                        },
                    )
                }
            }
            item {
                Row2(Icons.Outlined.LibraryAdd, "Add your own sound", "Pick an audio file (mp3, ogg, m4a, …)") {
                    addSound.launch(arrayOf("audio/*"))
                }
            }
            items(custom, key = { it.id }) { s ->
                ListItem(
                    leadingContent = { Icon(Icons.Outlined.Audiotrack, null) },
                    headlineContent = { Text(s.name) },
                    supportingContent = { Text("Custom sound") },
                    trailingContent = {
                        IconButton(onClick = {
                            runCatching {
                                ctx.contentResolver.releasePersistableUriPermission(
                                    Uri.parse(s.uri), Intent.FLAG_GRANT_READ_URI_PERMISSION
                                )
                            }
                            Mixer.removeCustom(s.id)
                        }) { Icon(Icons.Outlined.Delete, "Remove") }
                    },
                )
            }

            item { Header("Presets") }
            item {
                Row2(Icons.Outlined.FileDownload, "Import presets",
                    "From an exported file or a DMS plugin_settings.json") {
                    importLauncher.launch(arrayOf("application/json", "text/*", "application/octet-stream"))
                }
            }
            item {
                Row2(Icons.Outlined.FileUpload, "Export presets", "${presets.size} presets, DMS-compatible JSON") {
                    exportLauncher.launch("ambient-presets.json")
                }
            }

            item { Header("Background") }
            item {
                Row2(
                    if (unrestricted) Icons.Outlined.BatteryFull else Icons.Outlined.BatteryAlert,
                    "Battery optimization",
                    if (unrestricted) "Unrestricted: playback won't be killed overnight"
                    else "Restricted: tap to allow background playback all night",
                ) {
                    if (!unrestricted) {
                        runCatching {
                            ctx.startActivity(
                                Intent(AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                                    .setData(Uri.parse("package:${ctx.packageName}"))
                            )
                        }.onFailure {
                            ctx.startActivity(Intent(AndroidSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                        }
                    } else {
                        ctx.startActivity(
                            Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS)
                                .setData(Uri.parse("package:${ctx.packageName}"))
                        )
                    }
                }
            }

            item { Header("About") }
            item {
                ListItem(
                    leadingContent = { Icon(Icons.Outlined.Info, null) },
                    headlineContent = { Text("Ambient 1.0.0") },
                    supportingContent = {
                        Text("Android port of the DMS Ambient Sound plugin by Loc Huynh. Sounds from Blanket and Blankie.")
                    },
                )
            }
        }
    }

    val presetChoices = listOf("" to "Nothing") + presets.map { it.name to it.name }
    when (dialog) {
        "autoplay" -> ChoiceDialog("Play when the app opens", presetChoices, settings.autoPlayPreset, { dialog = null }) { v ->
            Mixer.updateSettings { it.copy(autoPlayPreset = v) }
        }
        "tile" -> ChoiceDialog("Quick Settings tile preset",
            listOf("" to "Last mix or first preset") + presets.map { it.name to it.name },
            settings.tilePreset, { dialog = null }) { v -> Mixer.updateSettings { it.copy(tilePreset = v) } }
        "timer" -> ChoiceDialog("Default duration", TIMER_OPTIONS.map { it to formatMinutes(it) },
            settings.defaultTimer, { dialog = null }) { v -> Mixer.updateSettings { it.copy(defaultTimer = v) } }
        "whendone" -> ChoiceDialog("When the timer ends", listOf("stop" to "Stop sounds", "mute" to "Mute"),
            settings.whenDone, { dialog = null }) { v -> Mixer.updateSettings { it.copy(whenDone = v) } }
        "fade" -> ChoiceDialog("Fade length", listOf(1, 3, 5, 10, 15).map { it to "$it min" },
            settings.fadeMinutes, { dialog = null }) { v -> Mixer.updateSettings { it.copy(fadeMinutes = v) } }
    }
}

@Composable
private fun Header(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 4.dp),
    )
}

@Composable
private fun Row2(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        leadingContent = { Icon(icon, null) },
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle) },
    )
}

@Composable
private fun <T> ChoiceDialog(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onDismiss: () -> Unit,
    onSelect: (T) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                options.forEach { (value, label) ->
                    Row(
                        Modifier.fillMaxWidth()
                            .selectable(selected = value == selected, role = Role.RadioButton) {
                                onSelect(value); onDismiss()
                            }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = value == selected, onClick = null)
                        Text(label, Modifier.padding(start = 16.dp), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

private fun toast(ctx: android.content.Context, msg: String) = Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()

private fun displayName(ctx: android.content.Context, uri: Uri): String {
    val raw = runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: "Custom sound"
    return raw.substringBeforeLast('.').replace('_', ' ').replace('-', ' ').trim().ifEmpty { "Custom sound" }
}
