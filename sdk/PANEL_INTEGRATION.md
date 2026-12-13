# FeaturesticSDK panel integration

FeaturesticBox ab **sirf** cPanel par hosted FeaturesticSDK key panel se activate
hoti hai. Purana V3 panel (ECDH + signed JSON envelope) poora hata diya gaya hai.

## Panel

| Item | Value |
| --- | --- |
| Base | `https://featuresticsdk.parallaxserver.online` |
| Endpoint | `POST /api/verify.php` |
| Transport | form-encoded `key`, `nonce`, `app_sig`, `app_pkg` |
| Signature | panel RSA-SHA256 over `status|expires_at|nonce|ts`, base64 in `sig` |
| Public key | `projects/FeaturesticSDK-panel/pubkey-base64.txt` (base64 DER SPKI) |

Endpoint aur public key source me plain strings ke taur par nahi hain — dono
XOR-masked byte arrays se banate hain aur unke SHA-256 self-checks hain:

- URL SHA-256: `1d66d2ec579ae83f0ff72c56ff31f62eaa2b6c94008049f4fb5fc67f5d1e9700`
- Public key SHA-256: `10c74a0abc8cee108b004c998138699a54b8aecd395f7d4a2aefb5cbd8aec34b`

Client verify karta hai: signature, nonce echo, `|ts - deviceNow| < 300s`,
`status == valid`, aur `expires_at > ts`. Koi bhi error = fail closed.

## Loader usage

```java
// Background thread se (ya async variant):
net_62v.external.MetaActivationManager.activateSdk(userKey);
boolean ok = net_62v.external.MetaActivationManager
        .activateSdkAndWait(context, userKey);   // sirf background thread se call karein
boolean active = net_62v.external.MetaActivationManager.getActivatedStatus();
String msg = net_62v.external.MetaActivationManager.getServerMessage();
```

`activateSdk()` background thread par panel ko call karta hai. Key empty hone par
activation nahi hoti (`❌ Panel key required`). Success par hi `license_cache`
me `activated=true`, `lease_expires_at`, `server_status=online` likhe jate hain.
`getActivatedSdk()` tabhi true deta hai jab panel verification recent ho aur
lease expire na hua ho.

Agar loader khud `FeaturesticKeyPanelBridge.verifyKeyOrTestingMode(ctx, key)`
call karta hai to bhi wahi `FeaturesticPanelAuth` use hoti hai.

## Panel-side requirements

- Panel config `allowed_app_sigs` me loader ke **current signing certificate**
  ka SHA-256 hona chahiye. Naye keystore se rebuild karne par dono jagah update
  karein (panel config + loader), warna panel HTTP 403 `app_not_allowed` dega.
- Key ka `package_mode='approved'` ho to `app_pkg` ko `key_allowed_packages` me
  approve karna padega; nahi to `package_pending` / `package_required` aata hai.
- Test key (`is_test=1`) panel se effectivecally expire nahi hoti.

## Common messages

| Message | Matlab |
| --- | --- |
| `Panel key required` | Key empty ya context missing |
| `Panel HTTP 403` | Signing cert panel allowlist me nahi |
| `Package not approved by panel` | app_pkg approve nahi hua |
| `Panel signature invalid` | Public key / response tampered |
| `Device clock out of sync` | Device time 5 min se zyada off |
| `Panel nonce mismatch` | Response dobara/replay ya proxy ne badla |
| `Key expired` / `Key revoked` | Panel ne key invalidate ki |
| `Panel offline: ...` | Network ya parse error — fail closed |

## Kya hataya gaya

| Hissa | Status |
| --- | --- |
| `android/MetaCore/SecureSdkApiClient.kt` (V3 ECDH client) | deleted |
| `android/MetaCore/SdkIdentityGuard.kt` (uska helper) | deleted |
| `RNative.getSdkPanelEndpoint()` + native decoder + JNI entry | removed |
| `BuildConfig.SDK_PANEL_KEY_ID`, `SDK_PANEL_ECDH_PUBLIC_KEY` | removed |
| Loader-injectable endpoint / public key / custom validator | no-op |
| Keyless direct activation in `RemoteManager` | removed |

Native `SdkIdentityGuard.cpp` aur `SDK_PANEL_SIGNING_PUBLIC_KEY` sirf isliye
rahe hain kyunki woh native identity-guard JNI ka hissa hai; activation path me
inhe ab koi role nahi hai.

## Development override

`FeaturesticKeyPanelBridge.setKeylessTestingMode(true)` sirf local testing ke
liye hai (default `false`). Release me ise kabhi true na karein.
