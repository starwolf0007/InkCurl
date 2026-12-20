package eu.kanade.tachiyomi.ui.security

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.biometric.BiometricPrompt
import androidx.fragment.app.FragmentActivity
import eu.kanade.tachiyomi.ui.base.activity.BaseActivity
import eu.kanade.tachiyomi.ui.base.delegate.SecureActivityDelegate
import eu.kanade.tachiyomi.util.system.AuthenticatorUtil
import eu.kanade.tachiyomi.util.system.AuthenticatorUtil.startAuthentication
import logcat.LogPriority
import mihon.app.di.appGraph
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.system.logcat
import tachiyomi.i18n.*
import tachiyomi.i18n.MR

/**
 * Unlocks the app and can open an error log supplied by a notification.
 */
class UnlockActivity : BaseActivity() {

    private var handledErrorLog = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.data == null) {
            authenticate(null)
        }
    }

    override fun onResume() {
        super.onResume()
        val errorLog = intent.data ?: return
        if (handledErrorLog) return
        handledErrorLog = true

        // The process lifecycle has applied the lock delay by the time this activity resumes.
        if (appGraph.securityPreferences.useAuthenticator.get() && SecureActivityDelegate.requireUnlock) {
            authenticate(errorLog)
        } else {
            viewErrorLog(errorLog)
        }
    }

    private fun authenticate(errorLog: Uri?) {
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
                    if (errorLog == null) finishAffinity() else finish()
                }

                override fun onAuthenticationSucceeded(
                    activity: FragmentActivity?,
                    result: BiometricPrompt.AuthenticationResult,
                ) {
                    super.onAuthenticationSucceeded(activity, result)
                    SecureActivityDelegate.unlock()
                    if (errorLog == null) finish() else viewErrorLog(errorLog)
                }
            },
        )
    }

    private fun viewErrorLog(uri: Uri) {
        if (isFinishing || isDestroyed) return
        try {
            startActivity(
                Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "text/plain")
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
                },
            )
        } catch (_: ActivityNotFoundException) {
            logcat(LogPriority.WARN) { "No activity can view the error log" }
        } finally {
            finish()
        }
    }
}
