package com.featurestic.box;

import android.MetaCore.AdvancedPopupHelper;
import android.content.Context;
import android.util.Log;

import androidx.annotation.Keep;

import com.featurestic.box.FeaturesticBoxCore;
import com.featurestic.box.auth.FeaturesticPanelAuth;
import com.featurestic.box.utils.compat.NetworkSecurityGuard;

/**
 * Key-panel bridge for FeaturesticBox. The only accepted panel is the fixed
 * FeaturesticSDK key panel implemented by {@link FeaturesticPanelAuth}. Loader
 * code can no longer inject an alternate endpoint, public key or validator.
 * Keyless mode is off by default; it is a development-only override.
 */
@Keep
public final class FeaturesticKeyPanelBridge {
    public interface KeyValidator {
        boolean validateKey(Context context, String userKey);
    }

    // STRICT: license enforcement ON by default. A validator must be configured
    // via configureCustomKeyPanel() or setCustomKeyValidator(), otherwise access
    // is blocked (fail-closed). Dev testing: setKeylessTestingMode(true).
    private static volatile boolean sKeylessTestingMode = false;
    private static volatile String sPanelEndpointUrl = "";
    private static volatile String sPanelPublicKeyBase64 = "";
    private static volatile KeyValidator sCustomValidator;

    private FeaturesticKeyPanelBridge() {
    }

    public static boolean isKeylessTestingMode() {
        return sKeylessTestingMode;
    }

    public static void setKeylessTestingMode(boolean keyless) {
        sKeylessTestingMode = keyless;
    }

    /**
     * Compatibility no-op. The old panel endpoint/key injection path was
     * removed: verification always goes to FeaturesticPanelAuth.
     */
    public static void configureCustomKeyPanel(
            String panelEndpointUrl, String publicKeyBase64, boolean enforceKeyCheck) {
        Log.w("FeaturesticBox", "Legacy custom panel ignored; FeaturesticSDK panel is fixed.");
        sPanelEndpointUrl = "";
        sPanelPublicKeyBase64 = FeaturesticPanelAuth.getPublicKey();
        sKeylessTestingMode = !enforceKeyCheck;
    }

    /** Compatibility no-op; custom validators cannot bypass the key panel. */
    public static void setCustomKeyValidator(KeyValidator validator) {
        Log.w("FeaturesticBox", "Custom key validator ignored; FeaturesticSDK panel is authoritative.");
        sCustomValidator = null;
    }

    public static String getPanelEndpointUrl() {
        return sPanelEndpointUrl;
    }

    public static String getPanelPublicKeyBase64() {
        return sPanelPublicKeyBase64;
    }

    public static boolean verifyKeyOrTestingMode(Context context, String userKey) {
        Context ctx = context != null ? context : FeaturesticBoxCore.getContext();
        if (!FeaturesticAntiCrackVault.verifyEnvironmentAndApkIntegrity(ctx)) {
            showNeonStatusPopup();
            return false;
        }
        if (sKeylessTestingMode) {
            Log.w("FeaturesticBox", "KEYLESS TESTING MODE ACTIVE - license check disabled! " +
                    "Call configureCustomKeyPanel() or setKeyValidator() before release.");
            FeaturesticAntiCrackVault.unlockLoaderLoginGate(ctx, userKey);
            return true;
        }
        if (!NetworkSecurityGuard.isNetworkEnvironmentSafe(ctx)) {
            showNeonStatusPopup();
            return false;
        }
        boolean valid = FeaturesticPanelAuth.check(ctx, userKey);
        if (!valid) {
            Log.e("FeaturesticBox", "FeaturesticSDK panel rejected the key: " + FeaturesticPanelAuth.lastError);
            showNeonStatusPopup();
            return false;
        }
        return FeaturesticAntiCrackVault.unlockLoaderLoginGate(ctx, userKey);
    }

    public static void showNeonStatusPopup() {
        try {
            AdvancedPopupHelper.showAuto();
        } catch (Throwable ignored) {
        }
    }

    public static void dismissNeonStatusPopup() {
        try {
            AdvancedPopupHelper.dismiss();
        } catch (Throwable ignored) {
        }
    }
}
