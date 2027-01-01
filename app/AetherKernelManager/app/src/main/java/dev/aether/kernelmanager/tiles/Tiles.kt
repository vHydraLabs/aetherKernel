package dev.aether.kernelmanager.tiles

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dev.aether.kernelmanager.AetherApp
import dev.aether.kernelmanager.auto.AppWatcherService
import dev.aether.kernelmanager.auto.GameMode
import dev.aether.kernelmanager.kernel.Profile
import kotlin.concurrent.thread

private fun TileService.app() = application as AetherApp

private fun Tile.set(state: Int, sub: String?) {
    this.state = state
    subtitle = sub
    updateTile()
}

/** Kernel profile: each tap moves to the next one (Balanced, Battery Saver, Performance, Gaming). */
class ProfileTileService : TileService() {
    private val cycle = listOf(Profile.BALANCED, Profile.BATTERY, Profile.PERFORMANCE, Profile.GAMING)

    override fun onStartListening() = show()

    private fun show() {
        val a = app()
        val tile = qsTile ?: return
        if (!a.controller.deviceSupported || a.store.defaults.isEmpty()) {
            tile.set(Tile.STATE_UNAVAILABLE, "Open the app once"); return
        }
        val p = a.store.activeProfile ?: Profile.BALANCED
        tile.set(if (p == Profile.BALANCED) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE, p.title)
    }

    override fun onClick() {
        val a = app()
        if (a.store.defaults.isEmpty() || a.auto.gameMode) { show(); return }
        val next = cycle[(cycle.indexOf(a.store.activeProfile ?: Profile.BALANCED) + 1) % cycle.size]
        qsTile?.set(Tile.STATE_ACTIVE, "${next.title}…")
        thread(name = "aether-tile") { a.controller.applyProfile(next); show() }
    }
}

/** Game mode on and off (GameMode). */
class GameTileService : TileService() {
    override fun onStartListening() = show()

    private fun show() {
        val on = app().auto.gameMode
        qsTile?.set(if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE, if (on) "On" else "Off")
    }

    override fun onClick() {
        val a = app()
        val on = !a.auto.gameMode
        qsTile?.set(if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE, "…")
        thread(name = "aether-tile") { GameMode.set(a, on); show() }
    }
}

/** FPS meter on and off; needs the app watcher. */
class FpsTileService : TileService() {
    override fun onStartListening() = show()

    private fun show() {
        val tile = qsTile ?: return
        if (AppWatcherService.instance == null) { tile.set(Tile.STATE_UNAVAILABLE, "Turn on the app watcher"); return }
        val on = app().auto.fpsMeter
        tile.set(if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE, if (on) "On" else "Off")
    }

    override fun onClick() {
        val w = AppWatcherService.instance ?: return show()
        val on = !app().auto.fpsMeter
        app().auto.fpsMeter = on
        w.setFps(on)
        show()
    }
}
