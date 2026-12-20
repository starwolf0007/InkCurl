package eu.kanade.tachiyomi.ui.security

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.biometric.BiometricPrompt
import androidx.fragment.app.FragmentActivity
import eu.kanade.tachiyomi.ui.base.activity.BaseActivity
import eu.kanade.tachiyomi.ui.base.delegate.SecureActivityDelegate
import eu.kanade.tachiyomi.util.system.AuthenticatorUtil
import eu.kanade.tachiyomi.util.system.AuthenticatorUtil.startAuthentication
import eu.kanade.tachiyomi.util.system.toShareIntent
import logcat.LogPriority
import mihon.app.di.appGraph
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.system.logcat
import tachiyomi.i18n.*
import tachiyomi.i18n.MR

/**
 * Blank activity with a BiometricPrompt.
 */
class UnlockActivity : BaseActivity() {

    private var shareRequestStarted = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.data == null) authenticateApp()
    }

    override fun onPostResume() {
        super.onPostResume()
        val backupUri = intent.data ?: return
        if (shareRequestStarted) return
        shareRequestStarted = true

        // The process foreground callback has now applied the configured lock delay.
        if (appGraph.securityPreferences.useAuthenticator.get() && SecureActivityDelegate.requireUnlock) {
            authenticateApp(backupUri)
        } else {
            shareBackup(backupUri)
        }
    }

    private fun authenticateApp(backupUri: Uri? = null) {
        startAuthentication(
            stringResource(MR.strings.unlock_app_title, stringResource(MR.strings.app_name)),
            confirmationRequired = false,
            callback = object : AuthenticatorUtil.AuthenticationCallback() {
                override fun onAuthenticationError(
                    activity: FragmentActivity?,
                    errorCode: Int,
                    errString: CharSequence,
                ) {
                    super.onAuthenticationError(activity, errorCode, errString)
                    logcat(LogPriority.ERROR) { errString.toString() }
                    if (backupUri == null) finishAffinity() else finish()
                }

                override fun onAuthenticationSucceeded(
                    activity: FragmentActivity?,
                    result: BiometricPrompt.AuthenticationResult,
                ) {
                    super.onAuthenticationSucceeded(activity, result)
                    SecureActivityDelegate.unlock()
                    if (backupUri == null) finish() else shareBackup(backupUri)
                }
            },
        )
    }

    private fun shareBackup(uri: Uri) {
        val chooser = uri.toShareIntent(this, "application/x-protobuf+gzip").apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(chooser)
        finish()
    }
}
