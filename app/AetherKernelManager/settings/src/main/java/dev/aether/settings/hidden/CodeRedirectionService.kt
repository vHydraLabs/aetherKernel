package dev.aether.settings.hidden

import android.net.Uri
import android.telecom.CallRedirectionService
import android.telecom.PhoneAccountHandle
import dev.aether.settings.SettingsApp

/**
 * *<code># in the Phone app, then call: Telecom asks this service about every
 * outgoing call that is not an emergency call (NewOutgoingCallIntentBroadcaster,
 * CallRedirectionProcessor), MMI codes such as *1234# included, before anything
 * reaches the network. Only the code set in aetherSettings is caught: that call is
 * cancelled (nothing is sent to the carrier) and the hidden apps open. Any other
 * number or code goes on unchanged, at once.
 *
 * The app holds the CALL_REDIRECTION role while hidden apps are on
 * (HiddenApps.setRole). Telecom cancels a call when this service does not answer
 * in time, so nothing slow happens before the answer.
 */
class CodeRedirectionService : CallRedirectionService() {
    override fun onPlaceCall(handle: Uri, initialPhoneAccount: PhoneAccountHandle, allowInteractiveResponse: Boolean) {
        val code = HiddenApps.dialedCode(handle.schemeSpecificPart)
        if (code == null || !HiddenApps.enabled(this) || !HiddenApps.matches(this, code)) {
            placeCallUnmodified()
            return
        }
        cancelCall()
        val shell = (application as SettingsApp).shell
        Thread({ HiddenApps.openList(shell) }, "aether-hidden-open").start()
    }
}
