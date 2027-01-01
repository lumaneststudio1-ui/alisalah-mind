package com.alisalah.mind.data.niko

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.alisalah.mind.data.local.AppSettingsStore

class NikoTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        val store = AppSettingsStore(this)
        val settings = store.load()
        if (NikoVoiceService.isRunning.value) {
            NikoVoiceService.stop(this)
            store.save(settings.copy(alwaysOnVoiceEnabled = false))
        } else {
            runCatching {
                NikoVoiceService.start(this)
                store.save(settings.copy(alwaysOnVoiceEnabled = true))
            }
        }
        refreshTile()
    }

    private fun refreshTile() {
        val tile = qsTile ?: return
        val running = NikoVoiceService.isRunning.value
        tile.state = if (running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = if (running) "نيكو يستمع" else "نيكو الصوتي"
        tile.updateTile()
    }
}
