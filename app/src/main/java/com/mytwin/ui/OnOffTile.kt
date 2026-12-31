package com.mytwin.ui

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.mytwin.AppGraph
import com.mytwin.MyTwinApp
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** Turns MyTwin on and off from Android's Quick Settings. */
class OnOffTile : TileService() {
    private val graph: AppGraph get() = (application as MyTwinApp).graph
    private var watching: Job? = null

    /** The panel is open. */
    override fun onStartListening() {
        val prefs = graph.prefs
        watching?.cancel()
        watching = graph.scope.launch {
            combine(prefs.active, prefs.privacyRead) { active, _ -> active }.collect { show(it, prefs.mayReadMessages) }
        }
    }

    override fun onStopListening() {
        watching?.cancel()
        watching = null
    }

    override fun onClick() {
        if (graph.prefs.mayReadMessages) graph.setActive(!graph.prefs.active.value)
    }

    private fun show(active: Boolean, usable: Boolean) {
        // Null once the panel has closed.
        val tile = qsTile ?: return
        tile.state = if (!usable) Tile.STATE_UNAVAILABLE else if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.subtitle = if (!usable) "Open MyTwin first" else if (active) "On" else "Off"
        tile.updateTile()
    }
}
