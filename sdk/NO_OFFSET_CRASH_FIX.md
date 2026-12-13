# No-offset crash fix (`libanogs.so`)

FeaturesticBox ab crash-fix ke liye per-game offsets par depend nahi karta.
Game update ke baad koi naya offset add/sync karne ki zarurat nahi hai.

## Kya badla

| Area | Pehle | Ab |
| --- | --- | --- |
| Offset source | `featurestic_anogs_offsets.txt` (panel/host) + hardcoded BGMI defaults | Koi offset file nahi padha jata, hardcoded defaults nahi |
| Trap discovery | Offsets primary, runtime scan fallback | Runtime auto-discovery hi primary (Mundo-style) |
| Game gate | Sirf `com.pubg.imobile` par patch | Koi bhi virtual game jo `libanogs.so` map kare — koi hardcoded package nahi |
| Android 16+ crash | `dl_iterate_phdr` GOT patch | Wahi patch har scan par reassert hota hai |
| `setAnogsRetOffsets(...)` | File likhta tha | Compatibility no-op + purani stale file delete |

## Kaise kaam karta hai

1. `BoxCore.cpp` ka `patchAnogsCrashFixerCallback` mapped `libanogs.so` dhundta hai.
2. Executable `PT_LOAD` segments me `MOVZ W8, #0..15 ... BR X8` crash traps aur
   unke aage wale chote `BL` wrappers scan karke unke function starts nikalta hai.
3. Un jagahon par `RET` (`0xD65F03C0`) patch karta hai — yahi crash rokta hai.
4. `libanogs.so` ka `dl_iterate_phdr` GOT entry safe wrapper par patch hota hai,
   jisse Android 16+ par `dlpi_name = NULL` wale crashes nahi aate.
5. Jo offsets runtime me mile hain wo sirf diagnostic ke liye
   `featurestic_anogs_discovered.txt` me likhe jate hain — inhe dobara crash fix
   me kabhi nahi padha jata.

Verification log (logcat):

```
FeaturesticCore: applyCrashFixer patched N/M libanogs.so offsets (buildId=...)
```

`patched > 0` ka matlab auto-discovery kaam kar rahi hai.

## Loader integration (koi badlav nahi)

```java
// Pehle (ab zarurat nahi, lekin compile to karta hai):
FeaturesticBoxCore.get().setAnogsRetOffsets("com.pubg.imobile", "0x2191B0,...");

// Ab:
ParallaxLoader-equivalent launch bas:
FeaturesticBoxCore.get().launchApp(context, "com.pubg.imobile", userId);
```

Purane loaders jo panel se offsets lekar `setAnogsRetOffsets()` call karte hain,
unhe rebuild karne ki zarurat nahi — call ab ignore hoti hai aur koi crash nahi hota.

## Design note

Yeh approach FeaturesticMundoSDK ke `triggerAnogsAutoFix()` se match karta hai aur
ParallaxBox (PBOX) ki us property ko follow karta hai jisme SDK activation/offset
ke liye kisi panel par depend nahi karta — sab kuch local aur runtime me hota hai.
