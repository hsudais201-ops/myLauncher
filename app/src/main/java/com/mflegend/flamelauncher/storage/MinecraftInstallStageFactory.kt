package com.mflegend.flamelauncher.storage

/**
 * Builds ordered transfer stages from the exact missing-artifact plan.
 * Verified reusable artifacts are excluded by preflight and therefore never
 * appear in a download stage.
 */
fun createMinecraftInstallStages(plan: InstallPreflightPlan): List<MinecraftInstallStage> {
    val order = listOf("libraries", "assets", "versions")
    val grouped = plan.missingArtifacts.groupBy { artifact ->
        artifact.relativePath?.substringBefore('/')
            ?: throw IllegalArgumentException("Planned artifact is missing its destination path")
    }
    require(grouped.keys.all { it in order }) {
        "Install plan contains an unsupported Minecraft artifact root"
    }
    return order.mapNotNull { root ->
        grouped[root]?.let { artifacts ->
            MinecraftInstallStage(root, artifacts)
        }
    }
}
