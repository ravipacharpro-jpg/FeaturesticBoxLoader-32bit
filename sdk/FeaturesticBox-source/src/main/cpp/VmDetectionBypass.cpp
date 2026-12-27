#include "VmDetectionBypass.h"

#include "IO.h"
#include "SystemPropertiesHook.h"
#include "VMClassLoaderHook.h"

#include <atomic>
#include <cstring>

namespace {

std::atomic<bool> sInstalled{false};

// Paths used by commodity Android emulators/virtualization layers as positive
// fingerprints. Redirecting them to a nonexistent path makes File.exists(),
// access(), stat() and libc open() report "absent" to the guest app.
void hideVirtualArtifacts() {
    static const char *kHiddenPaths[] = {
        "/dev/qemu_pipe", "/dev/qemi", "/dev/vboxguest", "/dev/vboxuser",
        "/dev/hgfs", "/dev/hgcmouse", "/dev/vmci", "/dev/vmmon", "/dev/vmware",
        "/dev/virtio-ports", "/dev/virtio-ports/", "/dev/vport",
        "/sys/module/qemu", "/sys/module/virtio", "/sys/module/vmwgfx",
        "/sys/class/dmi/id/product_name", "/sys/class/dmi/id/sys_vendor",
        "/sys/class/dmi/id/product_version", "/sys/class/dmi/id/board_name",
        "/proc/qemu", "/proc/vmmemctl", "/proc/vmware",
        "/sys/devices/virtual", "/sys/kernel/debug/qemu", "/sys/kernel/debug/kvm",
        "/system/bin/qemu-props", "/system/bin/qemu-system", "/system/etc/qemu",
        "/system/lib/libc_malloc_debug_qemu.so", "/system/lib64/libc_malloc_debug_qemu.so",
        "/data/qemu", "/sdcard/qemu", "/data/local/tmp/qemu",
    };
    for (const char *p : kHiddenPaths) {
        IO::addRule(p, "/dev/null/featurestic_absent");
    }
}

// Public property overrides. Values mirror a normal user build so anti-emulator
// heuristics that read these keys never see a virtual-device marker.
void sanitizePublicProperties() {
    SystemPropertiesHook::setProp("ro.kernel.qemu", "0");
    SystemPropertiesHook::setProp("ro.boot.qemu", "0");
    SystemPropertiesHook::setProp("ro.hardware.virtual", "0");
    SystemPropertiesHook::setProp("init.svc.qemu-props", "stopped");
    SystemPropertiesHook::setProp("persist.sys.emulator", "0");
    SystemPropertiesHook::setProp("debug.featurestic.virtual_env", "0");
    SystemPropertiesHook::setProp("ro.boot.selinux", "enforcing");
    SystemPropertiesHook::setProp("ro.build.selinux", "1");
    SystemPropertiesHook::setProp("ro.adb.secure", "1");
    SystemPropertiesHook::setProp("service.adb.root", "0");
    SystemPropertiesHook::setProp("ro.kernel.android.checkjni", "0");
    SystemPropertiesHook::setProp("ro.boot.verifiedbootstate", "green");
    SystemPropertiesHook::setProp("ro.boot.flash.locked", "1");
}

} // namespace

void VmDetectionBypass::init(JNIEnv *env) {
    if (sInstalled.exchange(true)) return;

    hideVirtualArtifacts();
    sanitizePublicProperties();

    if (env != nullptr) {
        // Hide the container runtime from Class.forName()/findLoadedClass() probes.
        VMClassLoaderHook::hideVirtualEnv();
    }
}
