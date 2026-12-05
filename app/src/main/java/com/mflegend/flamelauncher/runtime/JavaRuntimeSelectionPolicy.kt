package com.mflegend.flamelauncher.runtime

/** Selects only Java-major and preliminary ARM64 candidate checks; it never loads a runtime. */
internal object JavaRuntimeSelectionPolicy {
    fun findExactMajor(
        requiredJavaMajorVersion: Int?,
        candidates: List<AndroidJavaRuntimeManager.InstalledRuntime>
    ): AndroidJavaRuntimeManager.InstalledRuntime? {
        if (requiredJavaMajorVersion == null || requiredJavaMajorVersion < 1) return null
        return candidates.firstOrNull {
            it.isPotentialArm64Candidate && it.javaMajorVersion == requiredJavaMajorVersion
        }
    }
}
