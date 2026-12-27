#pragma once

#include <jni.h>

// Hides FeaturesticBox's virtual container from in-guest environment checks.
// Called once from nativeHook() during SDK install.
class VmDetectionBypass {
public:
    static void init(JNIEnv *env);
};
