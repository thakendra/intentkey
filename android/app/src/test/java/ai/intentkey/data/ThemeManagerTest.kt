package ai.intentkey.data

import ai.intentkey.core.theme.ThemeCategory
import ai.intentkey.core.theme.ThemeColors
import ai.intentkey.core.theme.ThemeListing
import ai.intentkey.core.theme.ThemePrice
import ai.intentkey.core.theme.ThemeProblem
import ai.intentkey.core.theme.ThemeSpec
import ai.intentkey.net.NetworkException
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ThemeManagerTest {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val dir: File = createTempDirectory("themes").toFile()

    private fun spec(id: String, label: String = "#F5F5F5") = ThemeSpec(
        schema = 1, id = id, version = 1, name = id.replaceFirstChar { it.uppercase() }, creator = "IntentKey Design",
        category = ThemeCategory.DARK, dark = true,
        colors = ThemeColors(listOf("#101010"), "#2A2A2A", "#3A3A3A", "#1E1E1E", "#2E2E2E", label, "#B0B0B0", "#7C9CFF", "#0B1020"),
    )

    private fun listing(spec: ThemeSpec, price: ThemePrice = ThemePrice.FREE) =
        ThemeListing(spec, file = "${spec.id}.json", sha256 = "x", price = price, installs = 3, publishedAt = "2026-10-01")

    private class FakeSource(var listings: List<ThemeListing>, val json: Json) : ThemeSource {
        var online = true
        var overrideBytes: ByteArray? = null
        val downloads = ArrayList<String>()
        override suspend fun catalog(): List<ThemeListing> {
            if (!online) throw NetworkException(false, IOException("offline"))
            return listings
        }
        override suspend fun download(listing: ThemeListing): ByteArray {
            if (!online) throw NetworkException(false, IOException("offline"))
            downloads += listing.id
            return overrideBytes ?: json.encodeToString(ThemeSpec.serializer(), listing.spec).toByteArray()
        }
        override suspend fun rate(themeId: String, stars: Int) = stars.toDouble() to 1
    }

    private class FakePrefs : ThemePrefs {
        override var appliedId = DEFAULT_THEME_ID
        override var favorites = emptySet<String>()
        override suspend fun setApplied(id: String) { appliedId = id }
        override suspend fun setFavorites(ids: Set<String>) { favorites = ids }
    }

    private val remote = FakeSource(listOf(listing(spec("graphite")), listing(spec("ocean"), ThemePrice.PREMIUM)), json)
    private val sampleSource = FakeSource(listOf(listing(spec("paper")).copy(file = null, installs = null)), json)
    private val prefs = FakePrefs()
    private fun manager(library: ThemeLibrary = ThemeLibrary(dir, json)) = ThemeManager(remote, sampleSource, library, prefs)

    @Test
    fun `catalog comes from the community, then the saved copy, then bundled samples`() = runTest {
        val themes = manager()
        themes.refresh()
        assertEquals(CatalogOrigin.COMMUNITY, themes.catalog.value.origin)
        remote.online = false
        themes.refresh()
        assertEquals(CatalogOrigin.SAVED, themes.catalog.value.origin)
        assertEquals(listOf("graphite", "ocean"), themes.catalog.value.listings.map { it.id })
        assertTrue(themes.catalog.value.offline)

        val fresh = ThemeManager(remote, sampleSource, ThemeLibrary(createTempDirectory("empty").toFile(), json), prefs)
        fresh.refresh()
        assertEquals(CatalogOrigin.SAMPLE, fresh.catalog.value.origin)
        assertEquals(listOf("paper"), fresh.catalog.value.listings.map { it.id })
    }

    @Test
    fun `installing validates, stores and survives a restart, and applying and uninstalling are safe`() = runTest {
        val themes = manager()
        themes.load()
        themes.refresh()
        assertEquals(ThemeResult.Done, themes.install(themes.catalog.value.listings.first { it.id == "graphite" }))
        assertTrue(File(dir, "installed/graphite.json").isFile)
        assertTrue(themes.apply("graphite"))
        assertEquals("graphite", prefs.appliedId)

        val restarted = manager()
        restarted.load()
        assertTrue(restarted.isInstalled("graphite"))
        assertEquals("graphite", prefs.appliedId)

        assertEquals(ThemeResult.Done, restarted.install(restarted.catalog.value.listings.firstOrNull() ?: listing(spec("graphite"))))
        assertEquals(1, remote.downloads.size, "an installed theme is not downloaded again")

        assertFalse(restarted.uninstall(DEFAULT_THEME_ID), "built-in themes stay")
        assertTrue(restarted.uninstall("graphite"))
        assertEquals(DEFAULT_THEME_ID, prefs.appliedId, "removing the applied theme switches back to Default")
        assertFalse(File(dir, "installed/graphite.json").exists())
        assertFalse(restarted.apply("graphite"), "only installed themes can be applied")
    }

    @Test
    fun `invalid or mismatched files are rejected and nothing is stored`() = runTest {
        val themes = manager()
        themes.refresh()
        val graphite = themes.catalog.value.listings.first { it.id == "graphite" }
        remote.overrideBytes = json.encodeToString(ThemeSpec.serializer(), spec("graphite", label = "#2B2B2B")).toByteArray()
        assertEquals(ThemeResult.Rejected(ThemeProblem.LOW_CONTRAST), themes.install(graphite))
        remote.overrideBytes = json.encodeToString(ThemeSpec.serializer(), spec("someone-else")).toByteArray()
        assertEquals(ThemeResult.Rejected(ThemeProblem.ID_MISMATCH), themes.install(graphite))
        remote.overrideBytes = "{\"schema\":1,\"exec\":\"rm -rf\"}".toByteArray()
        assertIs<ThemeResult.Rejected>(themes.install(graphite))
        assertFalse(themes.isInstalled("graphite"))
        assertTrue(File(dir, "installed").listFiles().orEmpty().isEmpty())
    }

    @Test
    fun `premium themes are never installed or marked purchased, and offline installs explain themselves`() = runTest {
        val themes = manager()
        themes.refresh()
        assertEquals(ThemeResult.PremiumUnavailable, themes.install(themes.catalog.value.listings.first { it.id == "ocean" }))
        assertTrue("ocean" !in remote.downloads)
        remote.online = false
        assertEquals(ThemeResult.Offline, themes.install(themes.catalog.value.listings.first { it.id == "graphite" }))
    }

    @Test
    fun `favorites toggle and an applied theme whose file is gone falls back to Default`() = runTest {
        val themes = manager()
        themes.toggleFavorite("graphite")
        themes.toggleFavorite("ocean")
        themes.toggleFavorite("graphite")
        assertEquals(setOf("ocean"), prefs.favorites)

        prefs.appliedId = "missing-theme"
        themes.load()
        assertEquals(DEFAULT_THEME_ID, prefs.appliedId)
    }

    @Test
    fun `sample themes install offline without statistics`() = runTest {
        remote.online = false
        val themes = ThemeManager(remote, sampleSource, ThemeLibrary(createTempDirectory("s").toFile(), json), prefs)
        themes.refresh()
        val paper = themes.catalog.value.listings.single()
        assertTrue(themes.availableOffline("paper"))
        assertEquals(ThemeResult.Done, themes.install(paper))
        assertTrue(themes.isInstalled("paper"))
    }
}
