package com.mflegend.flamelauncher.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MinecraftInstallStageFactoryTest {
    @Test
    fun groupsOnlyMissingArtifactsInDependencyOrder() {
        val library = InstallArtifact(
            "sha1:" + "a".repeat(40), 10L,
            "libraries/com/example/lib/1.0/lib-1.0.jar",
            "https://repo.example.com/lib.jar"
        )
        val asset = InstallArtifact(
            "sha1:" + "b".repeat(40), 20L,
            "assets/objects/bb/" + "b".repeat(40),
            "https://resources.download.minecraft.net/bb/" + "b".repeat(40)
        )
        val client = InstallArtifact(
            "sha1:" + "c".repeat(40), 30L,
            "versions/1.21.4/1.21.4.jar",
            "https://piston-data.mojang.com/client.jar"
        )
        val reusable = InstallArtifact(
            "sha1:" + "d".repeat(40), 40L,
            "assets/objects/dd/" + "d".repeat(40),
            "https://resources.download.minecraft.net/dd/" + "d".repeat(40)
        )
        val plan = prepareInstallPreflight(
            InstallPreflightRequest(
                versionId = "1.21.4",
                artifacts = listOf(client, library, asset, reusable),
                verifiedReusableContentKeys = setOf(reusable.contentKey),
                capacity = SafCapacityResult.Unknown(
                    SafCapacityResult.Reason.CAPACITY_NOT_EXPOSED_BY_TREE_GRANT
                )
            )
        )

        val stages = createMinecraftInstallStages(plan)

        assertEquals(listOf("libraries", "assets", "versions"), stages.map { it.id })
        assertEquals(listOf(library), stages[0].artifacts)
        assertEquals(listOf(asset), stages[1].artifacts)
        assertEquals(listOf(client), stages[2].artifacts)
        assertTrue(stages.flatMap { it.artifacts }.none { it.contentKey == reusable.contentKey })
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsMissingDestinationPath() {
        val plan = InstallPreflightPlan(
            "1.21.4",
            listOf(InstallArtifact("sha1:" + "a".repeat(40), 10L)),
            StoragePreflight.estimate(emptyList(), null)
        )
        createMinecraftInstallStages(plan)
    }
}
