package android.MetaCore

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import org.lsposed.lsparanoid.Obfuscate
import com.featurestic.box.FeaturesticBoxCore

@Obfuscate
class nk {

    companion object {
        @Volatile
        private var is_False: Boolean = true

        @JvmField
        @Volatile
        var Msg: String = "❌ Panel key required"

        const val PREFERENCE_NAME: String = "license_cache"

        @JvmStatic
        fun getActivatedSdk(): Boolean {
            is_False = true
            return RemoteManager.getInstance().getActivatedSdk()
        }

        @JvmStatic
        fun clearActivation(reason: String = "Panel key required") {
            is_False = true
            Msg = "❌ $reason"
        }

        @JvmStatic
        fun getServerMessage(): String {
            return Msg
        }

        @JvmStatic
        fun ismsg(msg: String?) {
            if (msg == null) return
            val ctx = FeaturesticBoxCore.getContext() ?: return
            Handler(Looper.getMainLooper()).post {
                try {
                    Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
                } catch (_: Exception) {
                }
            }
        }

        @JvmStatic
        fun setHidden(status: String?) {
            is_False = true
            if (!status.isNullOrBlank()) Msg = status
        }

        @JvmStatic
        fun setHidden(value: Boolean) {
            is_False = true
            Msg = if (value) "FeaturesticBox ready" else Msg
        }

        @JvmStatic
        fun GAH(): Boolean {
            return true
        }

        @JvmStatic
        fun getUrlHidden(): String {
            return ""
        }

        @JvmStatic
        fun 获取接口地址(): String {
            return ""
        }

        @JvmStatic
        fun isSystemApp(): Boolean {
            is_False = true
            return getActivatedSdk()
        }

        @JvmStatic
        fun checkExpiryManually(): String {
            return try {
                FeaturesticBoxCore.getContext()
                    ?.getSharedPreferences(PREFERENCE_NAME, Context.MODE_PRIVATE)
                    ?.getString("expiry", "") ?: ""
            } catch (_: Throwable) {
                ""
            }
        }

        @JvmStatic
        fun loadSavedStatus() {
            is_False = true
            Msg = try {
                FeaturesticBoxCore.getContext()
                    ?.getSharedPreferences(PREFERENCE_NAME, Context.MODE_PRIVATE)
                    ?.getString("server_message", "❌ Panel key required")
                    ?: "❌ Panel key required"
            } catch (_: Throwable) {
                "❌ Panel key required"
            }
        }
    }
}
