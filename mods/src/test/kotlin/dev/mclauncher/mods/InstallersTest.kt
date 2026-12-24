package dev.mclauncher.mods

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InstallersTest {
    @Test
    fun mapsNeoForgeVersionsToMinecraft() {
        assertEquals("1.21.1", Installers.neoForgeMinecraft("21.1.77"))
        assertEquals("1.21", Installers.neoForgeMinecraft("21.0.143"))
        assertEquals("26.1", Installers.neoForgeMinecraft("26.1.0.1-beta"))
        assertEquals("26.1.2", Installers.neoForgeMinecraft("26.1.2.130"))
        assertNull(Installers.neoForgeMinecraft("26.1.0.0-alpha.1+snapshot-1"))
        assertNull(Installers.neoForgeMinecraft("0.25w14craftmine.3-beta"))
    }

    @Test
    fun prefersNewestStableNeoForge() {
        val response = """{"versions":["21.1.9","21.1.100","21.1.101-beta","21.4.1"]}"""
        assertEquals(listOf("21.1.100", "21.1.9"), Installers.neoForgeVersions(response, "1.21.1"))
        assertEquals(listOf("26.4.0.2-beta", "26.4.0.1-beta"), Installers.neoForgeVersions(
            """{"versions":["26.4.0.1-beta","26.4.0.2-beta"]}""", "26.4"))
    }

    @Test
    fun prefersRecommendedForge() {
        val promotions = """{"promos":{"1.20.1-latest":"47.4.0","1.20.1-recommended":"47.3.0"}}"""
        assertEquals(listOf("47.3.0", "47.4.0"), Installers.forgeVersions(promotions, "1.20.1"))
        assertTrue(Installers.forgeVersions(promotions, "1.2.5").isEmpty())
    }

    @Test
    fun recognisesLoaderVersionIds() {
        fun loaderOf(id: String) = Loader.values().firstOrNull { it.matches(id) }
        assertEquals(Loader.FORGE, loaderOf("1.20.1-forge-47.3.0"))
        assertEquals(Loader.NEOFORGE, loaderOf("neoforge-21.1.77"))
        assertEquals(Loader.FABRIC, loaderOf("fabric-loader-0.16.0-1.21.1"))
        assertEquals(Loader.QUILT, loaderOf("quilt-loader-0.26.0-1.21.1"))
        assertNull(loaderOf("1.21.1"))
    }
}
