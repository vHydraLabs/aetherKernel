package dev.aether.kernelmanager.boot

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import dev.aether.kernelmanager.AetherApp
import dev.aether.kernelmanager.kernel.WriteOutcome
import dev.aether.kernelmanager.root.RootState
import kotlin.concurrent.thread

/**
 * Opt-in only. Re-applies the chosen profile after boot, with a guard: if
 * the previous boot-time apply never finished (device froze or rebooted),
 * apply-at-boot switches itself off and the kernel stays stock.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val app = context.applicationContext as AetherApp
        val store = app.store
        val profile = store.bootProfile ?: return

        if (store.bootApplyPending) {
            Log.w(TAG, "previous boot-time apply did not complete; disabling apply at boot")
            store.bootProfile = null
            store.bootApplyPending = false
            store.bootGuardTripped = true
            return
        }

        val pending = goAsync()
        thread(name = "aether-boot") {
            try {
                // Give vendor init and the perf HAL time to set their own values first.
                Thread.sleep(BOOT_DELAY_MS)
                if (app.shell.open() != RootState.GRANTED) return@thread
                store.bootApplyPending = true
                val out = app.controller.applyProfile(profile)
                out.filter { it !is WriteOutcome.Applied }.forEach { Log.i(TAG, "boot apply: $it") }
                store.bootApplyPending = false
            } catch (t: Throwable) {
                // An error is not a hang: clear the guard so only a real freeze trips it.
                store.bootApplyPending = false
                Log.e(TAG, "boot apply failed", t)
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        const val TAG = "AetherBoot"
        // goAsync() allows ~10 s; stay well inside it.
        const val BOOT_DELAY_MS = 4_000L
    }
}
