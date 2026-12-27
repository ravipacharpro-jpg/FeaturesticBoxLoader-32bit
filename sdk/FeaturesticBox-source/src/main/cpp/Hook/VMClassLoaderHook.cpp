#include <cstring>
#include "VMClassLoaderHook.h"
#import "JniHook/JniHook.h"
static bool hideXposedClass = false;
static bool hideVirtualEnvClass = false;

static bool isVirtualRuntimeClass(const char *name) {
    if (name == nullptr) return false;
    static const char *kPrefixes[] = {
        "com/featurestic/", "com.featurestic.",
        "com/rdx/loader/", "com.rdx.loader.",
        "com/parallax/", "com.parallax.",
        "com/vcore/", "com.vcore.",
        "top/niunaijun/", "top.niunaijun.",
        "black/", "black.",
        "android/MetaCore/", "android.MetaCore.",
        "net_62v/", "net_62v.",
        "VirtualCore", "FeaturesticBoxCore", "FeaturesticCore",
        "com/swift/sandhook/", "com.swift.sandhook.",
        "de/robv/android/xposed/", "de.robv.android.xposed.",
        "org/lsposed/", "org.lsposed.",
        "me/weishu/", "me.weishu.",
        "top/canyie/pine/", "top.canyie.pine.",
        "com/antigem/", "com.antigem.",
        "ai/antigem/", "ai.antigem.",
        "org/frida/", "org.frida.",
        "frida/", "frida.",
        "gum/", "gum.",
        "com/topjohnwu/", "com.topjohnwu.",
        "eu/chainfire/", "eu.chainfire.",
        "com/noshufou/", "com.noshufou.",
        "com/swift/", "com.swift.",
        "top/canyie/", "top.canyie.",
        "de/robv/", "de.robv.",
    };
    for (const char *prefix : kPrefixes) {
        if (strstr(name, prefix) == name) return true;
    }
    return false;
}

HOOK_JNI(jobject, findLoadedClass, JNIEnv *env, jobject obj, jobject class_loader, jstring name) {

    if (!env || !name) {
        return orig_findLoadedClass(env, obj, class_loader, name);
    }

    const char *nameC = env->GetStringUTFChars(name, nullptr);

    if (!nameC) {
        return orig_findLoadedClass(env, obj, class_loader, name);
    }

    if (hideXposedClass) {
        if (strstr(nameC,"de/robv/android/xposed/") ||
            strstr(nameC,"me/weishu/epic") ||
            strstr(nameC,"me/weishu/exposed") ||
            strstr(nameC,"me/weishu/reflection") ||
            strstr(nameC,"org/lsposed") ||
            strstr(nameC,"com/swift/sandhook") ||
            strstr(nameC,"top/canyie/pine") ||
            strstr(nameC,"de.robv.android") ||
            strstr(nameC,"me.weishu.epic") ||
            strstr(nameC,"me.weishu.exposed") ||
            strstr(nameC,"me.weishu.reflection") ||
            strstr(nameC,"org.lsposed") ||
            strstr(nameC,"com.swift.sandhook") ||
            strstr(nameC,"top.canyie.pine")) {

            env->ReleaseStringUTFChars(name, nameC);
            return nullptr;
        }
    }

    if (hideVirtualEnvClass && isVirtualRuntimeClass(nameC)) {
        env->ReleaseStringUTFChars(name, nameC);
        return nullptr;
    }

    jobject result = orig_findLoadedClass(env, obj, class_loader, name);

    env->ReleaseStringUTFChars(name, nameC);

    return result;
}

void VMClassLoaderHook::init(JNIEnv *env) {
    const char *className = "java/lang/VMClassLoader";
    JniHook::HookJniFun(env, className, "findLoadedClass", "(Ljava/lang/ClassLoader;Ljava/lang/String;)Ljava/lang/Class;",(void *) new_findLoadedClass,(void **) (&orig_findLoadedClass), true);
}

void VMClassLoaderHook::hideXposed() {
    hideXposedClass = true;
}

void VMClassLoaderHook::hideVirtualEnv() {
    hideVirtualEnvClass = true;
}
