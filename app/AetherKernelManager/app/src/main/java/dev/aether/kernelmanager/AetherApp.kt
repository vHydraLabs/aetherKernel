package dev.aether.kernelmanager

import android.app.Application
import dev.aether.kernelmanager.kernel.DeviceNodeAccess
import dev.aether.kernelmanager.kernel.KernelController
import dev.aether.kernelmanager.kernel.KernelProbe
import dev.aether.kernelmanager.kernel.SettingsStore
import dev.aether.kernelmanager.root.RootShell

class AetherApp : Application() {
    lateinit var shell: RootShell; private set
    lateinit var access: DeviceNodeAccess; private set
    lateinit var probe: KernelProbe; private set
    lateinit var store: SettingsStore; private set
    lateinit var controller: KernelController; private set
    lateinit var auto: dev.aether.kernelmanager.auto.AutoStore; private set

    override fun onCreate() {
        super.onCreate()
        shell = RootShell()
        access = DeviceNodeAccess(shell)
        probe = KernelProbe(access, System.getProperty("os.version").orEmpty())
        store = SettingsStore(this)
        controller = KernelController(access, probe, store)
        auto = dev.aether.kernelmanager.auto.AutoStore(this)
    }
}
