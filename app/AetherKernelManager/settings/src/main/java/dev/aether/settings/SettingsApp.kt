package dev.aether.settings

import android.app.Application
import dev.aether.kernelmanager.root.RootShell

/** aetherSettings: one root shell for the whole app. */
class SettingsApp : Application() {
    lateinit var shell: RootShell; private set

    override fun onCreate() {
        super.onCreate()
        shell = RootShell()
    }
}
