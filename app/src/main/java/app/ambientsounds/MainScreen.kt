@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package app.ambientsounds

import android.os.SystemClock
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

val TIMER_OPTIONS = listOf(15, 30, 45, 60, 90, 120, 180, 480)

fun formatMinutes(m: Int): String = when {
    m < 60 -> "$m min"
    m % 60 == 0 -> "${m / 60} h"
    else -> "%.1f h".format(m / 60f)
}

fun iconFor(id: String): ImageVector = when (id) {
    "rain" -> Icons.Filled.WaterDrop
    "storm" -> Icons.Filled.Thunderstorm
    "wind" -> Icons.Filled.Air
    "waves" -> Icons.Filled.Waves
    "stream" -> Icons.Filled.Water
    "birds" -> Icons.Filled.FlutterDash
    "forest" -> Icons.Filled.Forest
    "summer-night" -> Icons.Filled.DarkMode
    "fireplace" -> Icons.Filled.LocalFireDepartment
    "coffee-shop" -> Icons.Filled.LocalCafe
    "city" -> Icons.Filled.LocationCity
    "train" -> Icons.Filled.Train
    "boat" -> Icons.Filled.Sailing
    "guitar" -> Icons.Filled.MusicNote
    "warm-piano" -> Icons.Filled.Piano
    "ambient-music" -> Icons.Filled.LibraryMusic
    "lofi-beats" -> Icons.Filled.Headphones
    "fan" -> Icons.Filled.Toys
    "airplane" -> Icons.Filled.Flight
    "laundry-room" -> Icons.Filled.LocalLaundryService
    "white-noise" -> Icons.Filled.BlurOn
    "pink-noise" -> Icons.Filled.BlurLinear
    "brown-noise" -> Icons.Filled.BlurCircular
    "green-noise" -> Icons.Filled.LensBlur
    else -> Icons.Filled.Audiotrack
}

@Composable
fun rememberRemaining(endAt: Long): Long {
    val remaining by produceState(
        initialValue = if (endAt > 0) endAt - SystemClock.elapsedRealtime() else 0L,
        key1 = endAt,
    ) {
        while (endAt > 0) {
            value = (endAt - SystemClock.elapsedRealtime()).coerceAtLeast(0)
            delay(1000)
        }
        value = 0
    }
    return remaining
}

@Composable
fun MainScreen(onSettings: () -> Unit) {
    val state by Mixer.state.collectAsStateWithLifecycle()
    val presets by Mixer.presets.collectAsStateWithLifecycle()
    val settings by Mixer.settings.collectAsStateWithLifecycle()
    val custom by Mixer.customSounds.collectAsStateWithLifecycle()
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    var showTimer by remember { mutableStateOf(false) }
    var showSave by remember { mutableStateOf(false) }
    var showManage by remember { mutableStateOf(false) }

    val visible = Catalog.bundled.filter { it.id !in settings.hidden } + custom
    val groups = Catalog.categories.mapNotNull { cat ->
        visible.filter { it.category == cat }.takeIf { it.isNotEmpty() }?.let { cat to it }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text("Ambient") },
                actions = {
                    IconButton(onClick = onSettings) { Icon(Icons.Outlined.Settings, "Settings") }
                },
                scrollBehavior = scroll,
            )
        },
        bottomBar = {
            AnimatedVisibility(
                visible = state.playing.isNotEmpty(),
                enter = expandVertically(expandFrom = Alignment.Top),
                exit = shrinkVertically(shrinkTowards = Alignment.Top),
            ) {
                NowPlayingBar(state, onTimer = { showTimer = true })
            }
        },
    ) { pad ->
        val dir = LocalLayoutDirection.current
        LazyVerticalGrid(
            columns = GridCells.Adaptive(104.dp),
            contentPadding = PaddingValues(
                start = pad.calculateStartPadding(dir) + 16.dp,
                end = pad.calculateEndPadding(dir) + 16.dp,
                top = pad.calculateTopPadding(),
                bottom = pad.calculateBottomPadding() + 24.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "presets") {
                PresetSection(
                    presets = presets,
                    state = state,
                    onSave = { showSave = true },
                    onManage = { showManage = true },
                )
            }
            groups.forEach { (cat, sounds) ->
                item(span = { GridItemSpan(maxLineSpan) }, key = "h_$cat") {
                    Text(
                        cat,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 12.dp, bottom = 2.dp, start = 4.dp),
                    )
                }
                items(sounds, key = { it.id }) { s ->
                    SoundTile(s, s.id in state.playing, state.volumes[s.id] ?: 100)
                }
            }
        }
    }

    if (showTimer) TimerSheet(state, settings, onDismiss = { showTimer = false })
    if (showSave) {
        NameDialog(
            title = "Save mix as preset",
            initial = Mixer.nextPresetName(),
            confirm = "Save",
            onDismiss = { showSave = false },
            onConfirm = { Mixer.savePreset(it); showSave = false },
        )
    }
    if (showManage) ManagePresetsDialog(presets, state, onDismiss = { showManage = false })
}

@Composable
private fun PresetSection(presets: List<Preset>, state: MixState, onSave: () -> Unit, onManage: () -> Unit) {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Presets",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f).padding(start = 4.dp),
            )
            if (presets.isNotEmpty()) {
                IconButton(onClick = onManage) { Icon(Icons.Outlined.Edit, "Manage presets") }
            }
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            presets.forEach { p ->
                val active = Mixer.isActive(p, state)
                FilterChip(
                    selected = active,
                    onClick = { Mixer.togglePreset(p) },
                    label = { Text(p.name) },
                    leadingIcon = {
                        Icon(
                            if (active) Icons.Filled.Check else Icons.Filled.PlayArrow,
                            null, Modifier.size(FilterChipDefaults.IconSize),
                        )
                    },
                )
            }
            AssistChip(
                onClick = {
                    if (state.playing.isEmpty()) {
                        Toast.makeText(ctx, "Play some sounds first", Toast.LENGTH_SHORT).show()
                    } else onSave()
                },
                label = { Text("Save mix") },
                leadingIcon = { Icon(Icons.Filled.Add, null, Modifier.size(AssistChipDefaults.IconSize)) },
            )
        }
    }
}

@Composable
private fun SoundTile(sound: Sound, active: Boolean, volume: Int) {
    val cs = MaterialTheme.colorScheme
    val container by animateColorAsState(if (active) cs.primaryContainer else cs.surfaceContainerHigh, label = "c")
    val content by animateColorAsState(if (active) cs.onPrimaryContainer else cs.onSurface, label = "t")
    val badge by animateColorAsState(if (active) cs.primary else cs.surfaceContainerHighest, label = "b")
    val badgeIcon by animateColorAsState(if (active) cs.onPrimary else cs.onSurfaceVariant, label = "bi")

    Card(
        onClick = { Mixer.toggle(sound.id) },
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = container, contentColor = content),
        modifier = Modifier.height(144.dp),
    ) {
        Column(
            Modifier.fillMaxSize().padding(start = 8.dp, end = 8.dp, top = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier.size(46.dp).clip(CircleShape).background(badge),
                contentAlignment = Alignment.Center,
            ) {
                Icon(iconFor(sound.id), null, tint = badgeIcon)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                sound.name,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.weight(1f))
            if (active) {
                CompactSlider(volume / 100f, { Mixer.setVolume(sound.id, (it * 100).roundToInt()) })
            }
        }
    }
}

@Composable
private fun NowPlayingBar(state: MixState, onTimer: () -> Unit) {
    val remaining = rememberRemaining(state.timerEndAt)
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        tonalElevation = 3.dp,
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(
                state.playing.mapNotNull { Mixer.sound(it)?.name }.joinToString(" · "),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = Mixer::toggleMute) {
                    Icon(
                        if (state.muted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp,
                        if (state.muted) "Unmute" else "Mute",
                    )
                }
                Slider(
                    value = state.master / 100f,
                    onValueChange = { Mixer.setMaster((it * 100).roundToInt()) },
                    enabled = !state.muted,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    if (state.muted) "Muted" else "${state.master}%",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.width(56.dp).padding(start = 8.dp),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilterChip(
                    selected = state.timerEndAt > 0,
                    onClick = onTimer,
                    label = { Text(if (state.timerEndAt > 0) formatRemaining(remaining) else "Sleep timer") },
                    leadingIcon = { Icon(Icons.Outlined.Bedtime, null, Modifier.size(FilterChipDefaults.IconSize)) },
                )
                Spacer(Modifier.weight(1f))
                IconButton(onClick = Mixer::stopAll) { Icon(Icons.Filled.Stop, "Stop all") }
                Spacer(Modifier.width(8.dp))
                FloatingActionButton(
                    onClick = Mixer::playPause,
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    elevation = FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp),
                ) {
                    Icon(if (state.paused) Icons.Filled.PlayArrow else Icons.Filled.Pause, if (state.paused) "Play" else "Pause")
                }
            }
        }
    }
}

@Composable
private fun TimerSheet(state: MixState, settings: Settings, onDismiss: () -> Unit) {
    val remaining = rememberRemaining(state.timerEndAt)
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 32.dp)) {
            Text("Sleep timer", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(16.dp))
            if (state.timerEndAt > 0) {
                Text(
                    formatRemaining(remaining),
                    style = MaterialTheme.typography.displayMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    FilledTonalButton(onClick = { Mixer.extendTimer(15) }) { Text("+15 min") }
                    OutlinedButton(onClick = Mixer::cancelTimer) { Text("Cancel timer") }
                }
                Spacer(Modifier.height(20.dp))
            } else {
                Button(onClick = { Mixer.startTimer(settings.defaultTimer); onDismiss() }) {
                    Icon(Icons.Outlined.Bedtime, null, Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    Text("Start ${formatMinutes(settings.defaultTimer)}")
                }
                Spacer(Modifier.height(20.dp))
            }

            Text("Duration", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                TIMER_OPTIONS.forEach { m ->
                    FilterChip(
                        selected = state.timerEndAt > 0 && state.timerMinutes == m,
                        onClick = { Mixer.startTimer(m) },
                        label = { Text(formatMinutes(m)) },
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            Text("When done", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))
            val opts = listOf("stop" to "Stop sounds", "mute" to "Mute")
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                opts.forEachIndexed { i, (v, label) ->
                    SegmentedButton(
                        selected = settings.whenDone == v,
                        onClick = { Mixer.updateSettings { it.copy(whenDone = v) } },
                        shape = SegmentedButtonDefaults.itemShape(i, opts.size),
                    ) { Text(label) }
                }
            }

            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Fade out", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Lower the volume gradually over the last ${settings.fadeMinutes} min",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = settings.fade, onCheckedChange = { v -> Mixer.updateSettings { it.copy(fade = v) } })
            }
        }
    }
}

@Composable
fun NameDialog(title: String, initial: String, confirm: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true, label = { Text("Name") })
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text.trim()) }, enabled = text.isNotBlank()) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ManagePresetsDialog(presets: List<Preset>, state: MixState, onDismiss: () -> Unit) {
    var renaming by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<String?>(null) }
    val ctx = LocalContext.current

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Presets") },
        text = {
            Column {
                presets.forEachIndexed { i, p ->
                    ListItem(
                        headlineContent = { Text(p.name) },
                        supportingContent = {
                            Text(
                                p.sounds.joinToString(", ") { Mixer.sound(it)?.name ?: it },
                                maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                        },
                        trailingContent = {
                            Row {
                                IconButton(onClick = { renaming = p.name }) { Icon(Icons.Outlined.Edit, "Rename") }
                                IconButton(onClick = {
                                    if (state.playing.isEmpty()) {
                                        Toast.makeText(ctx, "Play some sounds first", Toast.LENGTH_SHORT).show()
                                    } else {
                                        Mixer.overwritePreset(p.name)
                                        Toast.makeText(ctx, "Updated ${p.name}", Toast.LENGTH_SHORT).show()
                                    }
                                }) { Icon(Icons.Outlined.Save, "Replace with current mix") }
                                IconButton(onClick = { deleting = p.name }) { Icon(Icons.Outlined.Delete, "Delete") }
                            }
                        },
                        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    )
                    if (i < presets.lastIndex) HorizontalDivider()
                }
                Text(
                    "Save icon replaces a preset with what is playing now.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )

    renaming?.let { name ->
        NameDialog("Rename preset", name, "Rename", onDismiss = { renaming = null }) {
            Mixer.renamePreset(name, it); renaming = null
        }
    }
    deleting?.let { name ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete \"$name\"?") },
            confirmButton = { TextButton(onClick = { Mixer.deletePreset(name); deleting = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun CompactSlider(value: Float, onChange: (Float) -> Unit) {
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Slider(
        value = value,
        onValueChange = onChange,
        interactionSource = interaction,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp).height(32.dp),
        thumb = {
            SliderDefaults.Thumb(
                interactionSource = interaction,
                thumbSize = androidx.compose.ui.unit.DpSize(4.dp, 24.dp),
            )
        },
        track = { st ->
            SliderDefaults.Track(
                sliderState = st,
                modifier = Modifier.height(10.dp),
                drawStopIndicator = null,
                thumbTrackGapSize = 3.dp,
            )
        },
    )
}
