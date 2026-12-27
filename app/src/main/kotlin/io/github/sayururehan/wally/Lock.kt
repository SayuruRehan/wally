package io.github.sayururehan.wally

import android.app.Activity
import android.app.KeyguardManager
import android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK
import android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.runtime.staticCompositionLocalOf

val LocalLock = staticCompositionLocalOf<Lock> { error("No activity") }

/** Asks Android to check that this is the phone's owner. Wally never sees a fingerprint or a PIN. */
class Lock(private val activity: ComponentActivity) {
    private val keyguard = activity.getSystemService(KeyguardManager::class.java)
    private var answer: ((Boolean) -> Unit)? = null
    private val askPin = activity.registerForActivityResult(StartActivityForResult()) { done(it.resultCode == Activity.RESULT_OK) }

    /** False if the phone has no PIN, pattern or password, so there is nothing to check against. */
    fun available() = keyguard.isDeviceSecure

    fun ask(title: String, onAnswer: (Boolean) -> Unit) {
        if (answer != null) return // Already asking.
        answer = onAnswer
        if (Build.VERSION.SDK_INT < 29) {
            @Suppress("DEPRECATION") val intent = keyguard.createConfirmDeviceCredentialIntent(title, null)
            if (intent == null) done(true) else askPin.launch(intent)
            return
        }
        val prompt = BiometricPrompt.Builder(activity).setTitle(title).setConfirmationRequired(false).apply {
            if (Build.VERSION.SDK_INT >= 30) setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)
            else @Suppress("DEPRECATION") setDeviceCredentialAllowed(true)
        }.build()
        prompt.authenticate(CancellationSignal(), activity.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) = done(true)
            override fun onAuthenticationError(code: Int, message: CharSequence?) = done(false)
        })
    }

    private fun done(ok: Boolean) { answer?.also { answer = null }?.invoke(ok) }

    /** Keeps Wally's content out of the recent apps screen. */
    fun hideInRecents(hide: Boolean) {
        if (Build.VERSION.SDK_INT >= 33) activity.setRecentsScreenshotEnabled(!hide)
        // Older versions can only do this by blocking screenshots too.
        else if (hide) activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
}
