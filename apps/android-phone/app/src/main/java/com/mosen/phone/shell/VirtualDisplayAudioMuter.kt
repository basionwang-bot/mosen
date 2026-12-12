package com.mosen.phone.shell

/**
 * Tracks packages automatically muted while running on Mosen's background Virtual Display
 * so background apps (Meituan, Douyin, Xiaohongshu, etc.) never blast unexpected sound
 * while the user is using their main screen, and restores audio cleanly on takeover or close.
 *
 * Pure logic with injectable shell runner for deterministic JVM unit testing.
 */
internal class VirtualDisplayAudioMuter(
    private val ownPackageName: String,
    private val runCmd: (String) -> Pair<Int, String>,
) {
    private val lock = Any()
    private val mutedPackages = LinkedHashSet<String>()

    fun mutedSnapshot(): Set<String> = synchronized(lock) { mutedPackages.toSet() }

    /**
     * Mutes [packageName] unless it is Mosen itself, a system UI package, or currently visible
     * on the user's physical display 0 (to avoid muting an app the user is actively watching).
     */
    fun muteForVirtualDisplay(packageName: String?, visibleOnMainDisplay: Set<String>): Boolean {
        val pkg = packageName?.trim().orEmpty()
        if (pkg.isEmpty() || pkg == ownPackageName || pkg in NEVER_MUTE_PACKAGES) return false
        if (pkg in visibleOnMainDisplay) return false

        synchronized(lock) {
            if (pkg in mutedPackages) return true
        }
        val (code, _) = runCmd("appops set ${shellQuote(pkg)} PLAY_AUDIO ignore")
        if (code == 0) {
            synchronized(lock) { mutedPackages += pkg }
            return true
        }
        return false
    }

    fun restorePackage(packageName: String?) {
        val pkg = packageName?.trim().orEmpty()
        if (pkg.isEmpty()) return
        val wasMuted = synchronized(lock) { mutedPackages.remove(pkg) }
        if (wasMuted) {
            runCmd("appops set ${shellQuote(pkg)} PLAY_AUDIO allow")
        }
    }

    fun restoreAll() {
        val toRestore = synchronized(lock) {
            val copy = mutedPackages.toList()
            mutedPackages.clear()
            copy
        }
        for (pkg in toRestore) {
            runCmd("appops set ${shellQuote(pkg)} PLAY_AUDIO allow")
        }
    }

    private fun shellQuote(s: String): String = "'${s.replace("'", "'\\''")}'"

    companion object {
        private val NEVER_MUTE_PACKAGES = setOf(
            "android",
            "com.android.systemui",
            "com.android.settings",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
            "com.android.incallui",
            "com.android.dialer",
        )
    }
}
