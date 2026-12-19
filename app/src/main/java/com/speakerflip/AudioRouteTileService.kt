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
        // subLabel/requestSync are API 24+/25+, well above our minSdk anyway.
        tile.subLabel = AudioRouter.currentOutputLabel(this)
        tile.requestSync()
        tile.updateTile()
    }
}
