package android.MetaCore

import android.content.Context
import org.lsposed.lsparanoid.Obfuscate
import com.featurestic.box.FeaturesticBoxCore
import com.featurestic.box.auth.FeaturesticPanelAuth
import com.featurestic.box.core.env.BEnvironment
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Panel-backed activation. The only trust source is the FeaturesticSDK key
 * panel (see FeaturesticPanelAuth). The former keyless/direct activation and
 * the old V3 panel client were removed.
 */
@Obfuscate
class RemoteManager private constructor() : IRemoteManager.Stub() {

    companion object {
        @JvmField
        val JUNIT_JAR = File(BEnvironment.getCacheDir(), "junit.apk")

        @JvmField
        val EMPTY_JAR = File(BEnvironment.getCacheDir(), "empty.apk")

        @Volatile
        private var instance: RemoteManager? = null

        @JvmField
        @Volatile
        var sEnableDaemonService: Boolean = true

        @JvmField
        @Volatile
        var sHideRoot: Boolean = true

        @JvmField
        @Volatile
        var sHideXposed: Boolean = true

        private val activationExec = Executors.newSingleThreadExecutor { r ->
            Thread(r, "Featurestic-PanelAuth").apply { isDaemon = true }
        }

        @Volatile
        private var activationInProgress: Boolean = false

        @Volatile
        private var activationLatch: CountDownLatch = CountDownLatch(0)

        @Volatile
        private var lastActivationSucceeded: Boolean = false

        @Volatile
        private var lastLeaseExpiresAt: Long = 0L

        @Volatile
        private var lastServerMessage: String = "❌ Panel key required"

        @JvmStatic
        fun getInstance(): RemoteManager {
            return instance ?: synchronized(this) {
                instance ?: RemoteManager().also { instance = it }
            }
        }
    }

    override fun activateSdk(userkey: String?) {
        val key = userkey?.trim().orEmpty()
        sEnableDaemonService = true
        sHideRoot = true
        sHideXposed = true

        if (key.isEmpty()) {
            activationInProgress = false
            lastActivationSucceeded = false
            lastLeaseExpiresAt = 0L
            lastServerMessage = "❌ Panel key required"
            activationLatch = CountDownLatch(0)
            nk.Msg = lastServerMessage
            persist(false, 0L)
            FeaturesticPanelAuth.clear()
            return
        }

        activationInProgress = true
        activationLatch = CountDownLatch(1)
        nk.Msg = "⏳ Verifying FeaturesticSDK key…"
        activationExec.execute {
            val ctx = FeaturesticBoxCore.getContext()
            val ok = FeaturesticPanelAuth.check(ctx, key)
            val expiresAt = FeaturesticPanelAuth.getLastExpiresAt()
            lastActivationSucceeded = ok
            lastLeaseExpiresAt = if (ok) expiresAt else 0L
            lastServerMessage = if (ok) {
                "✅ FeaturesticSDK key verified"
            } else {
                FeaturesticPanelAuth.lastError.ifBlank { "Key invalid, expired or offline" }
            }
            persist(ok, expiresAt)
            nk.Msg = lastServerMessage
            activationInProgress = false
            activationLatch.countDown()
        }
    }

    private fun persist(ok: Boolean, expiresAt: Long) {
        try {
            val expiryText = if (expiresAt > 0L) {
                SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(expiresAt * 1000L))
            } else {
                ""
            }
            FeaturesticBoxCore.getContext()
                ?.getSharedPreferences(nk.PREFERENCE_NAME, Context.MODE_PRIVATE)
                ?.edit()
                ?.putBoolean("activated", ok)
                ?.putString("expiry", expiryText)
                ?.putLong("lease_expires_at", if (ok) expiresAt else 0L)
                ?.putString("server_status", if (ok) "online" else "offline")
                ?.putString("server_message", lastServerMessage)
                ?.apply()
        } catch (_: Throwable) {
        }
    }

    fun awaitActivation(timeoutMillis: Long): Boolean {
        try {
            activationLatch.await(timeoutMillis, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        return lastActivationSucceeded
    }

    fun isActivationInProgress(): Boolean = activationInProgress

    override fun getActivatedSdk(): Boolean {
        val nowSec = System.currentTimeMillis() / 1000L
        val ok = lastActivationSucceeded &&
                lastLeaseExpiresAt > nowSec &&
                FeaturesticPanelAuth.isCurrentlyAuthorized()
        nk.Msg = lastServerMessage
        return ok
    }

    override fun getServerMessage(): String = lastServerMessage

    override fun getNetwork(): Boolean = lastActivationSucceeded
}
