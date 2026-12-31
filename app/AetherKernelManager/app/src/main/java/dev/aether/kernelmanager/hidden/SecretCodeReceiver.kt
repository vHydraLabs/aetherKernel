package dev.aether.kernelmanager.hidden

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * The Phone app sends *#*#<code>#*#* as a SECRET_CODE broadcast
 * (android_secret_code://<code>, frameworks/opt/telephony Phone.sendDialerSpecialCode),
 * allowed to start an activity. Any code reaches this receiver; only the one
 * set in aetherSettings opens the hidden apps.
 */
class SecretCodeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val code = intent.data?.host ?: return
        if (!HiddenApps.enabled(context) || !HiddenApps.matches(context, code)) return
        context.startActivity(
            Intent(context, HiddenAppsActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(HiddenAppsActivity.EXTRA_UNLOCKED, true)
        )
    }
}
