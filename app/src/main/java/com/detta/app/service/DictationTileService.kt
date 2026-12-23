package com.detta.app.service

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.detta.app.R
import com.detta.app.util.Permissions

/**
 * Riquadro rapido ("Detta") nel pannello delle impostazioni Android:
 * un tocco avvia la dettatura, un altro la ferma e la trascrive.
 */
class DictationTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTile()
    }

    override fun onClick() {
        super.onClick()
        when (DictationController.state.value) {
            DictationState.Idle -> {
                if (Permissions.hasOverlay(this)) FloatingBubbleService.start(this)
                DictationController.startRecording()
            }
            is DictationState.Recording -> DictationController.stopAndTranscribe()
            is DictationState.Transcribing -> Unit
        }
        updateTile()
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        tile.label = getString(R.string.app_name)
        tile.state = if (DictationController.state.value is DictationState.Recording) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }
}
