package ai.intentkey.data

import ai.intentkey.core.theme.ThemeCatalog
import ai.intentkey.core.theme.ThemeCheck
import ai.intentkey.core.theme.ThemeListing
import ai.intentkey.core.theme.ThemePrice
import ai.intentkey.core.theme.ThemeProblem
import ai.intentkey.core.theme.ThemeSpec
import ai.intentkey.core.theme.ThemeValidator
import ai.intentkey.net.ApiException
import ai.intentkey.net.IntentKeyApi
import ai.intentkey.net.NetworkException
import ai.intentkey.net.TransformRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File

/** Where Theme Studio's catalog comes from; swap implementations without touching the UI. */
interface ThemeSource {
    /** The catalog; throws when it can't be reached. */
    suspend fun catalog(): List<ThemeListing>
    /** The theme file for [listing], as published (validated by the caller). */
    suspend fun download(listing: ThemeListing): ByteArray
    /** Submits a 1–5 rating; returns the new average and count. */
    suspend fun rate(themeId: String, stars: Int): Pair<Double, Int>
}

/** The community catalog served by the IntentKey backend. */
class RemoteThemeSource(private val api: IntentKeyApi, private val tokens: TransformRepository) : ThemeSource {
    override suspend fun catalog(): List<ThemeListing> = api.themes().themes
    override suspend fun download(listing: ThemeListing): ByteArray {
        val file = listing.file ?: throw IllegalStateException("No file for ${listing.id}")
        val sha = listing.sha256 ?: throw IllegalStateException("No checksum for ${listing.id}")
        return tokens.withInstallToken { api.downloadTheme(it, file, sha) }
    }
    override suspend fun rate(themeId: String, stars: Int): Pair<Double, Int> =
        tokens.withInstallToken { api.rateTheme(it, themeId, stars) }.let { it.ratingAverage to it.ratingCount }
}

/**
 * Sample themes bundled with the app, used only when the community catalog can't be reached and
 * nothing is cached. They carry no statistics and can't be rated.
 */
class SampleThemeSource(private val readCatalog: () -> String, private val json: Json) : ThemeSource {
    override suspend fun catalog(): List<ThemeListing> =
        json.decodeFromString(ThemeCatalog.serializer(), readCatalog()).themes
            .map { it.copy(file = null, sha256 = null, installs = null, ratingAverage = null, ratingCount = null, creatorVerified = false) }

    override suspend fun download(listing: ThemeListing): ByteArray =
        json.encodeToString(ThemeSpec.serializer(), listing.spec).toByteArray()

    override suspend fun rate(themeId: String, stars: Int): Pair<Double, Int> = throw UnsupportedOperationException("Samples can't be rated")
}

/** Installed theme files and the last catalog seen online, under one directory. */
class ThemeLibrary(private val dir: File, private val json: Json) {
    private val installedDir get() = File(dir, "installed")
    private val catalogFile get() = File(dir, "catalog-cache.json")

    /** Installed themes, re-validated on every read so a damaged file is never applied. */
    fun installed(): Map<String, ThemeSpec> =
        installedDir.listFiles { f -> f.isFile && f.name.endsWith(".json") }.orEmpty()
            .mapNotNull { file -> (ThemeValidator.check(file.readBytes(), file.nameWithoutExtension) as? ThemeCheck.Valid)?.spec }
            .associateBy { it.id }

    fun save(spec: ThemeSpec, bytes: ByteArray) {
        installedDir.mkdirs()
        val target = File(installedDir, "${spec.id}.json")
        val partial = File(installedDir, "${spec.id}.json.part")
        partial.writeBytes(bytes)
        if (!partial.renameTo(target)) {
            target.delete()
            check(partial.renameTo(target)) { "Could not store theme ${spec.id}" }
        }
    }

    fun remove(id: String) {
        File(installedDir, "$id.json").takeIf { it.canonicalFile.parentFile == installedDir.canonicalFile }?.delete()
    }

    fun cacheCatalog(listings: List<ThemeListing>) {
        dir.mkdirs()
        catalogFile.writeText(json.encodeToString(ThemeCatalog.serializer(), ThemeCatalog(listings)))
    }

    fun cachedCatalog(): List<ThemeListing>? = runCatching {
        json.decodeFromString(ThemeCatalog.serializer(), catalogFile.readText()).themes
    }.getOrNull()
}

/** The applied theme and favorites, kept in the user's settings. */
interface ThemePrefs {
    val appliedId: String
    val favorites: Set<String>
    suspend fun setApplied(id: String)
    suspend fun setFavorites(ids: Set<String>)
}

class SettingsThemePrefs(private val settings: SettingsRepository) : ThemePrefs {
    override val appliedId: String get() = settings.current.themeId
    override val favorites: Set<String> get() = settings.current.favoriteThemes
    override suspend fun setApplied(id: String) = settings.update { it.copy(themeId = id) }
    override suspend fun setFavorites(ids: Set<String>) = settings.update { it.copy(favoriteThemes = ids) }
}

/** Where the catalog on screen came from, so the UI can say so. */
enum class CatalogOrigin {
    /** Live from the community catalog. */
    COMMUNITY,
    /** Saved from the last time the catalog was reached; installing new themes needs internet. */
    SAVED,
    /** Bundled sample themes: no statistics, shown only when no catalog is available. */
    SAMPLE,
}

data class CatalogState(
    val loading: Boolean = false,
    val listings: List<ThemeListing> = emptyList(),
    val origin: CatalogOrigin? = null,
    /** True when the community catalog couldn't be reached on the last refresh. */
    val offline: Boolean = false,
)

sealed interface ThemeResult {
    data object Done : ThemeResult
    data object Offline : ThemeResult
    data object PremiumUnavailable : ThemeResult
    data class Rejected(val problem: ThemeProblem) : ThemeResult
    data object Failed : ThemeResult
}

/**
 * Theme Studio's single source of truth: catalog, installed themes, favorites and the applied
 * theme. Every theme is validated before it is stored or applied, built-in themes can't be
 * removed, and nothing is marked as purchased.
 */
class ThemeManager(
    private val remote: ThemeSource,
    private val sample: ThemeSource,
    private val library: ThemeLibrary,
    private val prefs: ThemePrefs,
) {
    private val _catalog = MutableStateFlow(CatalogState())
    val catalog: StateFlow<CatalogState> = _catalog

    private val _installed = MutableStateFlow<Map<String, ThemeSpec>>(emptyMap())
    /** Installed themes by id (built-in themes are not listed here). */
    val installed: StateFlow<Map<String, ThemeSpec>> = _installed

    /** Reads installed themes from storage; call once at startup. */
    suspend fun load() {
        _installed.value = withContext(Dispatchers.IO) { library.installed() }
        if (prefs.appliedId != DEFAULT_THEME_ID && prefs.appliedId !in _installed.value) {
            prefs.setApplied(DEFAULT_THEME_ID) // The applied theme's file is gone (e.g. restored from backup).
        }
    }

    /** Fetches the community catalog, falling back to the saved copy, then to bundled samples. */
    suspend fun refresh() {
        _catalog.update { it.copy(loading = true) }
        val live = try {
            remote.catalog().filter { ThemeValidator.check(it.spec) is ThemeCheck.Valid }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        _catalog.value = when {
            live != null -> {
                withContext(Dispatchers.IO) { library.cacheCatalog(live) }
                CatalogState(listings = live, origin = CatalogOrigin.COMMUNITY)
            }
            else -> {
                val saved = withContext(Dispatchers.IO) { library.cachedCatalog() }
                if (saved != null) {
                    CatalogState(listings = saved, origin = CatalogOrigin.SAVED, offline = true)
                } else {
                    CatalogState(listings = runCatching { sample.catalog() }.getOrDefault(emptyList()), origin = CatalogOrigin.SAMPLE, offline = true)
                }
            }
        }
    }

    fun isInstalled(id: String) = id == DEFAULT_THEME_ID || id in _installed.value

    /** Usable without internet right now: built in, installed, or a bundled sample. */
    fun availableOffline(id: String) =
        isInstalled(id) || _catalog.value.origin == CatalogOrigin.SAMPLE

    /** Downloads (or copies a sample), validates and stores [listing]; does not apply it. */
    suspend fun install(listing: ThemeListing): ThemeResult {
        if (listing.price != ThemePrice.FREE) return ThemeResult.PremiumUnavailable
        if (isInstalled(listing.id)) return ThemeResult.Done
        val source = if (_catalog.value.origin == CatalogOrigin.SAMPLE || listing.file == null) sample else remote
        val bytes = try {
            source.download(listing)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: NetworkException) {
            return ThemeResult.Offline
        } catch (error: ApiException) {
            return if (error.code == "premium_unavailable") ThemeResult.PremiumUnavailable else ThemeResult.Failed
        } catch (_: Exception) {
            return ThemeResult.Failed
        }
        return when (val check = ThemeValidator.check(bytes, expectedId = listing.id)) {
            is ThemeCheck.Invalid -> ThemeResult.Rejected(check.problem)
            is ThemeCheck.Valid -> {
                withContext(Dispatchers.IO) { library.save(check.spec, bytes) }
                _installed.update { it + (check.spec.id to check.spec) }
                ThemeResult.Done
            }
        }
    }

    /**
     * Saves a theme made with the AI Theme Creator, after the same checks as a downloaded one
     * (size, schema and contrast). It is then applied like any installed theme.
     */
    suspend fun installGenerated(spec: ThemeSpec): ThemeResult {
        val bytes = GENERATED_JSON.encodeToString(ThemeSpec.serializer(), spec).toByteArray()
        return when (val check = ThemeValidator.check(bytes, expectedId = spec.id)) {
            is ThemeCheck.Invalid -> ThemeResult.Rejected(check.problem)
            is ThemeCheck.Valid -> {
                withContext(Dispatchers.IO) { library.save(check.spec, bytes) }
                _installed.update { it + (check.spec.id to check.spec) }
                ThemeResult.Done
            }
        }
    }

    /** Removes a downloaded theme. Built-in themes stay; removing the applied theme switches to Default. */
    suspend fun uninstall(id: String): Boolean {
        if (id == DEFAULT_THEME_ID || id !in _installed.value) return false
        if (prefs.appliedId == id) prefs.setApplied(DEFAULT_THEME_ID)
        withContext(Dispatchers.IO) { library.remove(id) }
        _installed.update { it - id }
        return true
    }

    /** Applies an installed theme (or Default); returns false for themes that aren't installed. */
    suspend fun apply(id: String): Boolean {
        if (!isInstalled(id)) return false
        prefs.setApplied(id)
        return true
    }

    suspend fun toggleFavorite(id: String) {
        val current = prefs.favorites
        prefs.setFavorites(if (id in current) current - id else current + id)
    }

    /** Rates an installed community theme and updates the catalog with the new totals. */
    suspend fun rate(id: String, stars: Int): ThemeResult {
        if (_catalog.value.origin != CatalogOrigin.COMMUNITY || id !in _installed.value) return ThemeResult.Failed
        return try {
            val (average, count) = remote.rate(id, stars.coerceIn(1, 5))
            _catalog.update { state ->
                state.copy(listings = state.listings.map { if (it.id == id) it.copy(ratingAverage = average, ratingCount = count) else it })
            }
            ThemeResult.Done
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: NetworkException) {
            ThemeResult.Offline
        } catch (_: Exception) {
            ThemeResult.Failed
        }
    }
}

private val GENERATED_JSON = Json { encodeDefaults = true }
