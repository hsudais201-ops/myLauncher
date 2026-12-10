package com.mflegend.flamelauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherDestinationTest {
    @Test
    fun destinationsHaveUniqueStableKeysAndLabels() {
        val destinations = LauncherDestination.entries

        assertEquals(destinations.size, destinations.map { it.name }.toSet().size)
        assertEquals(destinations.size, destinations.map { it.label }.toSet().size)
    }

    @Test
    fun navigationCoversCoreMinecraftWorkflows() {
        val labels = LauncherDestination.entries.map { it.label }.toSet()

        assertTrue("Home" in labels)
        assertTrue("Versions" in labels)
        assertTrue("Game Library" in labels)
        assertTrue("Profiles" in labels)
        assertTrue("Mods & Packs" in labels)
        assertTrue("Java Runtime" in labels)
        assertTrue("Settings" in labels)
    }
}
