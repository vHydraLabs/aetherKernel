package dev.aether.settings.battery

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dev.aether.settings.SettingsApp
import kotlin.concurrent.thread

/** Charge limit in Quick Settings: each tap moves to the next choice (none, 80, 85, 90 %). */
class ChargeLimitTileService : TileService() {
    private val shell get() = (application as SettingsApp).shell

    override fun onStartListening() { thread(name = "aether-charge-tile") { show(ChargeLimit.read(shell)) } }

    private fun show(s: ChargeLimit.State) {
        val tile = qsTile ?: return
        when (s) {
            is ChargeLimit.State.Ready -> {
                tile.state = if (s.limit == 0) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
                tile.subtitle = if (s.limit == 0) "100 %" else "${s.limit} %"
            }
            else -> { tile.state = Tile.STATE_UNAVAILABLE; tile.subtitle = if (s == ChargeLimit.State.NoRoot) "Necesita root" else "No disponible" }
        }
        tile.updateTile()
    }

    override fun onClick() {
        thread(name = "aether-charge-tile") {
            val s = ChargeLimit.read(shell)
            if (s is ChargeLimit.State.Ready) {
                val c = ChargeLimit.CHOICES
                ChargeLimit.apply(shell, c[(c.indexOf(s.limit).coerceAtLeast(0) + 1) % c.size])
            }
            show(ChargeLimit.read(shell))
        }
    }
}
