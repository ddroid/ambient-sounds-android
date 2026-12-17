package app.ambientsounds

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** Quick Settings tile: tap to toggle your favourite preset (like the plugin's middle-click). */
class AmbientTile : TileService() {

    companion object {
        fun refresh(ctx: Context) {
            runCatching { requestListeningState(ctx, ComponentName(ctx, AmbientTile::class.java)) }
        }
    }

    override fun onStartListening() {
        super.onStartListening()
        update()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        super.onClick()
        if (!Mixer.tileToggle()) {
            // Android refused a background service start: open the app, which starts it.
            val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (Build.VERSION.SDK_INT >= 34) {
                startActivityAndCollapse(
                    PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)
                )
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
        }
        update()
    }

    private fun update() {
        val tile = qsTile ?: return
        val s = Mixer.state.value
        val on = s.playing.isNotEmpty() && !s.paused
        tile.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= 29) {
            tile.subtitle = when {
                on -> "${s.playing.size} playing"
                else -> Mixer.settings.value.tilePreset.ifEmpty { "Off" }
            }
        }
        tile.updateTile()
    }
}
