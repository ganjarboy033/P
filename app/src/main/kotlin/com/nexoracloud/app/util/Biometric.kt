package com.nexoracloud.app.util

import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

private const val AUTHENTICATORS = BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL

/** Verifikasi sidik jari / wajah / kunci layar. onResult(ok, pesanError). */
fun authenticate(activity: FragmentActivity, title: String, onResult: (Boolean, String?) -> Unit) {
    if (BiometricManager.from(activity).canAuthenticate(AUTHENTICATORS) != BiometricManager.BIOMETRIC_SUCCESS) {
        onResult(false, "Biometrik / kunci layar belum diatur di perangkat ini.")
        return
    }
    val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onResult(true, null)
        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = onResult(false, errString.toString())
    })
    prompt.authenticate(
        BiometricPrompt.PromptInfo.Builder().setTitle(title).setSubtitle("Verifikasi identitas Anda").setAllowedAuthenticators(AUTHENTICATORS).build(),
    )
}
