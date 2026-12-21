package com.komuta.merkezi.security

import android.content.Context
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Gerçek kimlik doğrulama: Android Keystore AES-256-GCM ile şifrelenmiş PIN + BiometricPrompt parmak izi. */
class LockManager(private val context: Context) {

    private val prefs = context.getSharedPreferences("komuta_lock", Context.MODE_PRIVATE)

    private val _hasPin = MutableStateFlow(prefs.contains(KEY_CT))
    val hasPin: StateFlow<Boolean> = _hasPin.asStateFlow()

    private val _biometricEnabled = MutableStateFlow(prefs.getBoolean(KEY_BIO, true))
    val biometricEnabled: StateFlow<Boolean> = _biometricEnabled.asStateFlow()

    /** Ardışık başarısız PIN denemesi; 5'te 30 sn kilit. */
    private var fails = 0
    private var lockedUntil = 0L

    // ---- Keystore ---------------------------------------------------------------------------

    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KS).apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KS)
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return gen.generateKey()
    }

    /** PIN'i AES-256-GCM ile şifreleyip saklar. */
    fun setPin(pin: String): Boolean = try {
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val ct = cipher.doFinal(pin.toByteArray(Charsets.UTF_8))
        prefs.edit()
            .putString(KEY_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString(KEY_CT, Base64.encodeToString(ct, Base64.NO_WRAP))
            .apply()
        _hasPin.value = true
        fails = 0
        true
    } catch (_: Exception) {
        false
    }

    fun clearPin() {
        prefs.edit().remove(KEY_IV).remove(KEY_CT).apply()
        _hasPin.value = false
    }

    /** Kalan kilit süresi (sn), 0 ise deneme serbest. */
    fun lockoutSeconds(): Int {
        val left = lockedUntil - SystemClock.elapsedRealtime()
        return if (left > 0) ((left + 999) / 1000).toInt() else 0
    }

    fun verifyPin(pin: String): Boolean {
        if (lockoutSeconds() > 0) return false
        val ok = try {
            val iv = Base64.decode(prefs.getString(KEY_IV, null) ?: return false, Base64.NO_WRAP)
            val ct = Base64.decode(prefs.getString(KEY_CT, null) ?: return false, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
            val plain = cipher.doFinal(ct)
            MessageDigest.isEqual(plain, pin.toByteArray(Charsets.UTF_8))
        } catch (_: Exception) {
            false
        }
        if (ok) {
            fails = 0
        } else if (++fails >= 5) {
            fails = 0
            lockedUntil = SystemClock.elapsedRealtime() + 30_000
        }
        return ok
    }

    // ---- Biyometrik --------------------------------------------------------------------------

    fun setBiometricEnabled(v: Boolean) {
        _biometricEnabled.value = v
        prefs.edit().putBoolean(KEY_BIO, v).apply()
    }

    /** BiometricManager.BIOMETRIC_SUCCESS (0) = kayıtlı parmak izi var. */
    fun biometricStatus(): Int = BiometricManager.from(context).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)

    val biometricAvailable: Boolean get() = biometricStatus() == BiometricManager.BIOMETRIC_SUCCESS

    fun biometricStatusText(): String = when (biometricStatus()) {
        BiometricManager.BIOMETRIC_SUCCESS -> "HAZIR"
        BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> "PARMAK İZİ KAYITLI DEĞİL"
        BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE -> "SENSÖR YOK"
        BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE -> "SENSÖR KULLANILAMIYOR"
        else -> "DESTEKLENMİYOR"
    }

    sealed interface BioResult {
        data object Success : BioResult
        /** Parmak izi okundu ama eşleşmedi. */
        data object Mismatch : BioResult
        /** Kullanıcı vazgeçti / PIN'e geçti. */
        data object Cancelled : BioResult
        data class Error(val message: String) : BioResult
    }

    /** Gerçek BiometricPrompt gösterir. */
    fun authenticate(activity: FragmentActivity, title: String, subtitle: String, onResult: (BioResult) -> Unit) {
        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(activity, executor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onResult(BioResult.Success)
            override fun onAuthenticationFailed() = onResult(BioResult.Mismatch)
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                when (errorCode) {
                    BiometricPrompt.ERROR_USER_CANCELED, BiometricPrompt.ERROR_NEGATIVE_BUTTON, BiometricPrompt.ERROR_CANCELED ->
                        onResult(BioResult.Cancelled)
                    else -> onResult(BioResult.Error(errString.toString()))
                }
            }
        })
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setNegativeButtonText("ŞİFRE KULLAN")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .setConfirmationRequired(false)
            .build()
        prompt.authenticate(info)
    }

    private companion object {
        const val ANDROID_KS = "AndroidKeyStore"
        const val ALIAS = "komuta_pin_aes256"
        const val TRANSFORM = "AES/GCM/NoPadding"
        const val KEY_IV = "pin_iv"
        const val KEY_CT = "pin_ct"
        const val KEY_BIO = "bio_enabled"
    }
}
