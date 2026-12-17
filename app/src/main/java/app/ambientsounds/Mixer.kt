package app.ambientsounds

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

data class Sound(
    val id: String,
    val name: String,
    val category: String,
    val uri: String,
    val custom: Boolean = false,
)

object Catalog {
    val categories = listOf("Rain & water", "Nature", "Places", "Music", "Noise", "Custom")

    // Same 24 sounds, ids and order as the DMS ambientSound plugin.
    private val defs = listOf(
        "rain" to "Rain & water", "storm" to "Rain & water", "waves" to "Rain & water",
        "stream" to "Rain & water", "boat" to "Rain & water",
        "wind" to "Nature", "birds" to "Nature", "forest" to "Nature",
        "summer-night" to "Nature", "fireplace" to "Nature",
        "coffee-shop" to "Places", "city" to "Places", "train" to "Places",
        "airplane" to "Places", "laundry-room" to "Places", "fan" to "Places",
        "guitar" to "Music", "warm-piano" to "Music", "ambient-music" to "Music", "lofi-beats" to "Music",
        "white-noise" to "Noise", "pink-noise" to "Noise", "brown-noise" to "Noise", "green-noise" to "Noise",
    )

    val bundled: List<Sound> = defs.map { (id, cat) ->
        Sound(id, prettyName(id), cat, "asset:///sounds/$id.ogg")
    }

    fun prettyName(id: String) = id.replace('-', ' ').replaceFirstChar { it.uppercase() }
}

data class Preset(
    val name: String,
    val sounds: List<String>,
    val volume: Int,
    val volumes: Map<String, Int> = emptyMap(),
)

data class Settings(
    val defaultVolume: Int = 100,
    val defaultTimer: Int = 30,
    val whenDone: String = "stop", // stop | mute
    val fade: Boolean = true,
    val fadeMinutes: Int = 3,
    val autoPlayPreset: String = "",
    val tilePreset: String = "",
    val hidden: Set<String> = emptySet(),
)

data class MixState(
    val playing: Set<String> = emptySet(),
    val volumes: Map<String, Int> = emptyMap(),
    val master: Int = 100,
    val muted: Boolean = false,
    val paused: Boolean = false,
    val timerEndAt: Long = 0L, // SystemClock.elapsedRealtime() based
    val timerMinutes: Int = 0,
    val lastPlayed: Set<String> = emptySet(),
)

object Mixer {
    private const val TAG = "Mixer"
    private lateinit var app: Application
    private lateinit var sp: SharedPreferences

    private val _state = MutableStateFlow(MixState())
    val state: StateFlow<MixState> = _state
    private val _presets = MutableStateFlow<List<Preset>>(emptyList())
    val presets: StateFlow<List<Preset>> = _presets
    private val _settings = MutableStateFlow(Settings())
    val settings: StateFlow<Settings> = _settings
    private val _custom = MutableStateFlow<List<Sound>>(emptyList())
    val customSounds: StateFlow<List<Sound>> = _custom

    private var autoPlayed = false

    fun init(application: Application) {
        if (::app.isInitialized) return
        app = application
        sp = app.getSharedPreferences("ambient", Context.MODE_PRIVATE)
        if (!sp.getBoolean("seeded", false)) seed()
        _settings.value = loadSettings()
        _presets.value = parsePresets(JSONArray(sp.getString("presets", "[]")))
        _custom.value = loadCustom()
        _state.value = MixState(
            volumes = jsonToMap(JSONObject(sp.getString("volumes", "{}")!!)),
            master = _settings.value.defaultVolume,
        )
    }

    private fun seed() {
        runCatching {
            val o = JSONObject(app.assets.open("default_presets.json").bufferedReader().use { it.readText() })
            sp.edit()
                .putString("presets", o.getJSONArray("presets").toString())
                .putString("volumes", (o.optJSONObject("soundVolumes") ?: JSONObject()).toString())
                .apply()
        }.onFailure { Log.w(TAG, "seed failed", it) }
        sp.edit().putBoolean("seeded", true).apply()
    }

    // ---------- sounds ----------

    fun allSounds(): List<Sound> = Catalog.bundled + _custom.value
    fun sound(id: String): Sound? = allSounds().firstOrNull { it.id == id }

    // ---------- state changes ----------

    private fun set(transform: (MixState) -> MixState) {
        val old = _state.value
        val new = transform(old)
        if (new == old) return
        _state.value = new
        if (new.volumes != old.volumes) {
            sp.edit().putString("volumes", JSONObject(new.volumes as Map<*, *>).toString()).apply()
        }
        if (new.playing.isNotEmpty()) ensureService()
        AmbientTile.refresh(app)
    }

    /** Starts the playback service if needed. Returns false if Android refused. */
    fun ensureService(): Boolean {
        if (_state.value.playing.isEmpty() || AmbientService.running) return true
        return try {
            ContextCompat.startForegroundService(app, Intent(app, AmbientService::class.java))
            true
        } catch (e: Exception) {
            Log.w(TAG, "could not start service", e)
            false
        }
    }

    fun toggle(id: String) = set { s ->
        val p = if (id in s.playing) s.playing - id else s.playing + id
        s.copy(playing = p, paused = false, lastPlayed = if (p.isEmpty()) s.playing else s.lastPlayed)
    }

    fun drop(id: String) = set { it.copy(playing = it.playing - id) }

    fun setVolume(id: String, v: Int) = set { it.copy(volumes = it.volumes + (id to v.coerceIn(0, 100))) }
    fun setMaster(v: Int) = set { it.copy(master = v.coerceIn(0, 100), muted = false) }
    fun toggleMute() = set { it.copy(muted = !it.muted) }
    fun pause() = set { if (it.playing.isEmpty()) it else it.copy(paused = true) }
    fun resume() = set { s ->
        when {
            s.playing.isNotEmpty() -> s.copy(paused = false)
            s.lastPlayed.isNotEmpty() -> s.copy(playing = s.lastPlayed, paused = false)
            else -> s
        }
    }

    fun playPause() {
        val s = _state.value
        when {
            s.playing.isNotEmpty() -> if (s.paused) resume() else pause()
            s.lastPlayed.isNotEmpty() -> resume()
            _presets.value.isNotEmpty() -> loadPreset(_presets.value.first())
        }
    }

    fun stopAll() = set {
        it.copy(
            playing = emptySet(), paused = false, timerEndAt = 0L, timerMinutes = 0,
            lastPlayed = if (it.playing.isNotEmpty()) it.playing else it.lastPlayed,
        )
    }

    // ---------- presets ----------

    fun isActive(p: Preset, s: MixState = _state.value) =
        s.playing.isNotEmpty() && s.playing == p.sounds.filter { sound(it) != null }.toSet()

    fun loadPreset(p: Preset) = set {
        it.copy(
            playing = p.sounds.filter { id -> sound(id) != null }.toSet(),
            volumes = it.volumes + p.volumes,
            master = p.volume,
            muted = false,
            paused = false,
        )
    }

    fun togglePreset(p: Preset) = if (isActive(p)) stopAll() else loadPreset(p)

    fun nextPresetName(): String {
        var n = _presets.value.size + 1
        while (_presets.value.any { it.name == "Preset $n" }) n++
        return "Preset $n"
    }

    private fun currentAsPreset(name: String): Preset {
        val s = _state.value
        val ids = s.playing.toList()
        return Preset(name, ids, s.master, ids.associateWith { s.volumes[it] ?: 100 })
    }

    fun savePreset(name: String) {
        if (_state.value.playing.isEmpty()) return
        savePresets(_presets.value.filter { it.name != name } + currentAsPreset(name))
    }

    fun overwritePreset(name: String) {
        if (_state.value.playing.isEmpty()) return
        savePresets(_presets.value.map { if (it.name == name) currentAsPreset(name) else it })
    }

    fun renamePreset(old: String, new: String) {
        val n = new.trim()
        if (n.isEmpty() || _presets.value.any { it.name == n }) return
        savePresets(_presets.value.map { if (it.name == old) it.copy(name = n) else it })
        updateSettings {
            it.copy(
                autoPlayPreset = if (it.autoPlayPreset == old) n else it.autoPlayPreset,
                tilePreset = if (it.tilePreset == old) n else it.tilePreset,
            )
        }
    }

    fun deletePreset(name: String) = savePresets(_presets.value.filter { it.name != name })

    fun movePreset(name: String, delta: Int) {
        val list = _presets.value.toMutableList()
        val i = list.indexOfFirst { it.name == name }
        val j = i + delta
        if (i < 0 || j !in list.indices) return
        list.add(j, list.removeAt(i))
        savePresets(list)
    }

    private fun savePresets(list: List<Preset>) {
        _presets.value = list
        sp.edit().putString("presets", presetsToJson(list).toString()).apply()
    }

    fun exportJson(): String = JSONObject()
        .put("presets", presetsToJson(_presets.value))
        .put("soundVolumes", JSONObject(_state.value.volumes as Map<*, *>))
        .toString(2)

    /** Accepts this app's export, a bare preset array, or a DMS plugin_settings.json. */
    fun importJson(text: String): Int {
        val trimmed = text.trim()
        var volumes: JSONObject? = null
        val arr: JSONArray = if (trimmed.startsWith("[")) JSONArray(trimmed) else {
            var o = JSONObject(trimmed)
            if (o.has("ambientSound")) o = o.getJSONObject("ambientSound")
            volumes = o.optJSONObject("soundVolumes")
            o.optJSONArray("presets") ?: JSONArray()
        }
        val incoming = parsePresets(arr).map { p ->
            if (p.volumes.isEmpty() && volumes != null) {
                p.copy(volumes = p.sounds.associateWith { volumes.optInt(it, 100) })
            } else p
        }
        val names = incoming.map { it.name }.toSet()
        savePresets(_presets.value.filter { it.name !in names } + incoming)
        return incoming.size
    }

    // ---------- timer ----------

    fun startTimer(minutes: Int) = set {
        it.copy(timerEndAt = SystemClock.elapsedRealtime() + minutes * 60_000L, timerMinutes = minutes)
    }

    fun extendTimer(minutes: Int) = set {
        if (it.timerEndAt == 0L) it
        else it.copy(timerEndAt = it.timerEndAt + minutes * 60_000L, timerMinutes = it.timerMinutes + minutes)
    }

    fun cancelTimer() = set { it.copy(timerEndAt = 0L, timerMinutes = 0) }

    fun timerFinished() {
        if (_settings.value.whenDone == "mute") {
            set { it.copy(muted = true, timerEndAt = 0L, timerMinutes = 0) }
        } else {
            stopAll()
        }
    }

    // ---------- entry points ----------

    fun autoPlayOnOpen() {
        if (autoPlayed) return
        autoPlayed = true
        val name = _settings.value.autoPlayPreset
        if (name.isEmpty() || _state.value.playing.isNotEmpty()) return
        _presets.value.firstOrNull { it.name == name }?.let { loadPreset(it) }
    }

    /** Quick Settings tile: stop if playing, else play the chosen preset. Returns false if the service could not start. */
    fun tileToggle(): Boolean {
        val s = _state.value
        if (s.playing.isNotEmpty()) {
            stopAll(); return true
        }
        val p = _presets.value.firstOrNull { it.name == _settings.value.tilePreset }
        when {
            p != null -> loadPreset(p)
            s.lastPlayed.isNotEmpty() -> resume()
            _presets.value.isNotEmpty() -> loadPreset(_presets.value.first())
            else -> return true
        }
        return AmbientService.running || ensureService()
    }

    // ---------- settings ----------

    fun updateSettings(transform: (Settings) -> Settings) {
        val s = transform(_settings.value)
        _settings.value = s
        sp.edit()
            .putInt("defaultVolume", s.defaultVolume)
            .putInt("defaultTimer", s.defaultTimer)
            .putString("whenDone", s.whenDone)
            .putBoolean("fade", s.fade)
            .putInt("fadeMinutes", s.fadeMinutes)
            .putString("autoPlayPreset", s.autoPlayPreset)
            .putString("tilePreset", s.tilePreset)
            .putStringSet("hidden", s.hidden)
            .apply()
    }

    private fun loadSettings() = Settings(
        defaultVolume = sp.getInt("defaultVolume", 100),
        defaultTimer = sp.getInt("defaultTimer", 30),
        whenDone = sp.getString("whenDone", "stop")!!,
        fade = sp.getBoolean("fade", true),
        fadeMinutes = sp.getInt("fadeMinutes", 3),
        autoPlayPreset = sp.getString("autoPlayPreset", "")!!,
        tilePreset = sp.getString("tilePreset", "")!!,
        hidden = sp.getStringSet("hidden", emptySet())!!.toSet(),
    )

    fun toggleHidden(id: String) = updateSettings {
        it.copy(hidden = if (id in it.hidden) it.hidden - id else it.hidden + id)
    }

    // ---------- custom sounds ----------

    fun addCustom(uri: String, name: String) {
        val id = "custom:$uri"
        if (_custom.value.any { it.id == id }) return
        saveCustom(_custom.value + Sound(id, name, "Custom", uri, custom = true))
    }

    fun removeCustom(id: String) {
        drop(id)
        saveCustom(_custom.value.filter { it.id != id })
    }

    private fun saveCustom(list: List<Sound>) {
        _custom.value = list
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("uri", it.uri).put("name", it.name)) }
        sp.edit().putString("custom", arr.toString()).apply()
    }

    private fun loadCustom(): List<Sound> {
        val arr = JSONArray(sp.getString("custom", "[]"))
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            val uri = o.getString("uri")
            Sound("custom:$uri", o.getString("name"), "Custom", uri, custom = true)
        }
    }

    // ---------- json helpers ----------

    private fun jsonToMap(o: JSONObject): Map<String, Int> =
        o.keys().asSequence().associateWith { o.optInt(it, 100) }

    private fun parsePresets(arr: JSONArray): List<Preset> = (0 until arr.length()).mapNotNull { i ->
        val o = arr.optJSONObject(i) ?: return@mapNotNull null
        val sounds = o.optJSONArray("sounds") ?: JSONArray()
        Preset(
            name = o.optString("name", "Preset ${i + 1}"),
            sounds = (0 until sounds.length()).map { sounds.getString(it) },
            volume = o.optInt("volume", 100),
            volumes = o.optJSONObject("volumes")?.let { jsonToMap(it) } ?: emptyMap(),
        )
    }

    private fun presetsToJson(list: List<Preset>): JSONArray {
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(
                JSONObject()
                    .put("name", p.name)
                    .put("sounds", JSONArray(p.sounds))
                    .put("volume", p.volume)
                    .put("volumes", JSONObject(p.volumes as Map<*, *>))
            )
        }
        return arr
    }
}
