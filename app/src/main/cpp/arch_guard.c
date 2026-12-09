// Tiny native marker: Android packages this library only for arm64-v8a.
// It is not loaded at runtime; it makes the APK ABI-specific.
int browser_arch_guard(void) {
    return 64;
}
