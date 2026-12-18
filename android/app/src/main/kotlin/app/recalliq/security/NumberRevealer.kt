package app.recalliq.security

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.webkit.MimeTypeMap
import app.recalliq.data.image.ImageSource
import app.recalliq.domain.model.MemoryItem
import app.recalliq.domain.port.DocumentParser
import app.recalliq.domain.port.RawItem
import app.recalliq.domain.privacy.PrivacyFilter
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * Shows a full Aadhaar or PAN only after the phone's own lock (fingerprint, face or PIN) is passed.
 * The number is read again from the original file on this phone and is never stored.
 */
@Singleton
class NumberRevealer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val parsers: List<@JvmSuppressWildcards DocumentParser>,
) {
    /** Fingerprint, face or the screen lock. False when cancelled or the phone has no lock. */
    suspend fun unlock(activityContext: Context, reason: String): Boolean = suspendCancellableCoroutine { cont ->
        val activity = activityContext.findActivity() ?: return@suspendCancellableCoroutine cont.resume(false)
        val builder = BiometricPrompt.Builder(activity).setTitle("Unlock ReCalliQ").setSubtitle(reason)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setAllowedAuthenticators(Authenticators.BIOMETRIC_WEAK or Authenticators.DEVICE_CREDENTIAL)
        } else {
            @Suppress("DEPRECATION") builder.setDeviceCredentialAllowed(true)
        }
        val cancel = CancellationSignal()
        cont.invokeOnCancellation { cancel.cancel() }
        runCatching {
            builder.build().authenticate(cancel, activity.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { if (cont.isActive) cont.resume(true) }
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) { if (cont.isActive) cont.resume(false) }
            })
        }.onFailure { if (cont.isActive) cont.resume(false) }
    }

    /** The full number behind [masked], or null if the original file is gone or no longer shows it. */
    suspend fun reveal(item: MemoryItem, masked: String): String? = withContext(Dispatchers.Default) {
        val uri = item.sourceUri ?: return@withContext null
        val mime = mimeOf(uri)
        val parser = parsers.firstOrNull { it.supports(mime) } ?: return@withContext null
        val raw = RawItem(item.id, item.source, uri, mime, item.savedAt)
        runCatching { parser.parse(raw).text }.getOrNull()?.let { PrivacyFilter.unmask(it, masked) }
    }

    private fun mimeOf(uri: String): String = when {
        uri.startsWith(ImageSource.ASSET) -> "image/png"
        uri.startsWith("content://") -> context.contentResolver.getType(Uri.parse(uri)) ?: "application/octet-stream"
        else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(uri.substringAfterLast('.').lowercase()) ?: "application/octet-stream"
    }

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
}
