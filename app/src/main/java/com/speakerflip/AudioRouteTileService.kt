package com.speakerflip

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast

/**
 * Quick Settings tile: tap once -> media audio goes to the phone speaker
 * (Bluetooth stays on, A2DP profile disconnected). Tap again -> back to
 * Bluetooth/wired. No background work at all.
 */
class AudioRouteTileService : TileService() {

    override fun onClick() {
        val speakerOnly = !AudioRouter.isSpeakerForced(this)
        val message = AudioRouter.apply(this, speakerOnly)
        updateTile()
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    override fun onStartListening() {
        super.onStartListening()
        updateTile()
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        val forced = AudioRouter.isSpeakerForced(this)
        tile.label = getString(if (forced) R.string.tile_speaker else R.string.tile_auto)
        tile.state = if (forced) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        // subLabel/requestSync are invoked reflectively on purpose: some SDK
        // android.jar variants do not expose them at compile time, and the
        // runtime behavior is identical (they exist on every supported Android
        // version - they were introduced back in API 24/25).
        val subLabel = AudioRouter.currentOutputLabel(this)
        runCatching {
            tile.javaClass.getMethod("setSubLabel", String::class.java)
                .invoke(tile, subLabel)
        }
        runCatching {
            tile.javaClass.getMethod("requestSync").invoke(tile)
        }
        tile.updateTile()
    }
}
