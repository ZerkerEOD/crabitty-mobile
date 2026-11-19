package io.zerkersec.crabitty.platform.lock

import android.content.Context
import android.os.SystemClock
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import io.zerkersec.crabitty.brand.Brand
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Whether the phone can run the app lock (mobile.md 5.8). */
enum class LockAvailability {
    /** Biometrics or a screen lock (PIN, pattern, password) is set up. */
    READY,

    /** The phone has no screen lock: the user must set one first. */
    NO_SCREEN_LOCK,

    /** The phone cannot authenticate now (no hardware, a pending security update, ...). */
    UNAVAILABLE,
}

/**
 * The biometric app lock (mobile.md 5.8, 15.2 P1): optional, default off; on open and after the
 * chosen time in the background the app's screens are covered ([AppLockGate]) until the user
 * authenticates with biometrics or the device passcode (`BIOMETRIC_WEAK or DEVICE_CREDENTIAL`,
 * the one combination androidx.biometric 1.1.0 supports on API 26 to 35; no crypto object: the
 * lock guards the screens, not the keys, which must stay usable in the background, 6.1).
 *
 * One instance per process, created by the app shell (ANDAPP) at start with a settings source,
 * then [install]ed on `ProcessLifecycleOwner` (foreground = the first activity started,
 * background = the last one stopped). Everything runs on the main thread.
 *
 * Seam (ANDAPP): `AppLock { core?.settings()?.let { LockSettings(it.appLock, it.appLockAfterS.toLong()) } ?: LockSettings.OFF }`,
 * `install()` once, [settingsChanged] after `MobileCore.updateSettings`, the content wrapped in
 * [AppLockGate], and the hosting activity a `FragmentActivity` (BiometricPrompt needs one).
 */
class AppLock(
    settings: () -> LockSettings,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
) : DefaultLifecycleObserver {
    private val policy = LockPolicy(settings)
    private val lockedState = MutableStateFlow(false)
    private val messageState = MutableStateFlow<String?>(null)

    /** Whether the screens are covered. */
    val locked: StateFlow<Boolean> = lockedState.asStateFlow()

    /** A sentence about the last failed unlock (the system's text), or null. */
    val message: StateFlow<String?> = messageState.asStateFlow()

    /** Observes the process lifecycle; call once, on the main thread. */
    fun install(owner: LifecycleOwner = ProcessLifecycleOwner.get()) {
        owner.lifecycle.addObserver(this)
    }

    override fun onStart(owner: LifecycleOwner) {
        policy.onForeground(clock())
        publish()
    }

    override fun onStop(owner: LifecycleOwner) {
        policy.onBackground(clock())
        publish()
    }

    /** Call after the lock settings changed (turning the lock off unlocks). */
    fun settingsChanged() {
        policy.settingsChanged()
        publish()
    }

    /** Locks the screens now (when the lock is on). */
    fun lockNow() {
        policy.lockNow()
        publish()
    }

    /**
     * Shows the system prompt over [activity] when the app is locked and no prompt is up.
     * Success unlocks; an error keeps the app locked and its text goes to [message] (a
     * cancellation by the user shows nothing).
     */
    fun authenticate(activity: FragmentActivity) {
        if (!policy.beginAuth()) return
        messageState.value = null
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                policy.endAuth(success = true)
                messageState.value = null
                publish()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                policy.endAuth(success = false)
                messageState.value = if (errorCode in CANCELLED) null else errString.toString()
                publish()
            }
            // onAuthenticationFailed (a finger that did not match): the prompt stays up.
        }
        try {
            val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), callback)
            prompt.authenticate(promptInfo())
        } catch (e: RuntimeException) {
            // IllegalStateException when the activity's state is already saved, or
            // IllegalArgumentException for an authenticator set the phone refuses.
            policy.endAuth(success = false)
            messageState.value = TEXT_PROMPT_FAILED
            publish()
        }
    }

    /** The gate left the screen while a prompt was up: forget the attempt (still locked). */
    fun abandonPrompt() {
        if (policy.authenticating) {
            policy.endAuth(success = false)
            publish()
        }
    }

    private fun publish() {
        lockedState.value = policy.locked
    }

    companion object {
        /** The authenticators the lock accepts. */
        const val AUTHENTICATORS = BIOMETRIC_WEAK or DEVICE_CREDENTIAL

        private val CANCELLED = setOf(
            BiometricPrompt.ERROR_USER_CANCELED,
            BiometricPrompt.ERROR_NEGATIVE_BUTTON,
            BiometricPrompt.ERROR_CANCELED,
        )

        const val TEXT_PROMPT_FAILED = "The unlock prompt could not be shown. Try again."

        /** Whether the lock can be turned on (settings asks this before enabling it). */
        fun availability(context: Context): LockAvailability =
            when (BiometricManager.from(context).canAuthenticate(AUTHENTICATORS)) {
                BiometricManager.BIOMETRIC_SUCCESS -> LockAvailability.READY
                BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> LockAvailability.NO_SCREEN_LOCK
                else -> LockAvailability.UNAVAILABLE
            }

        /** A plain sentence for [LockAvailability] (settings shows it next to the switch). */
        fun sentence(availability: LockAvailability): String? = when (availability) {
            LockAvailability.READY -> null
            LockAvailability.NO_SCREEN_LOCK -> "Set a screen lock on this phone first."
            LockAvailability.UNAVAILABLE -> "This phone cannot use the app lock right now."
        }

        private fun promptInfo(): BiometricPrompt.PromptInfo =
            BiometricPrompt.PromptInfo.Builder()
                .setTitle("Unlock ${Brand.PRODUCT_NAME}")
                .setSubtitle("Use your fingerprint, face or screen lock")
                .setAllowedAuthenticators(AUTHENTICATORS)
                .setConfirmationRequired(false)
                .build()
    }
}
