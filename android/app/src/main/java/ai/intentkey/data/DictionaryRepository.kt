package ai.intentkey.data

import ai.intentkey.core.layout.KeyboardLayouts
import ai.intentkey.core.predict.CostModel
import ai.intentkey.core.predict.SuggestionEngine
import ai.intentkey.core.predict.WordDictionary
import android.content.res.AssetManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import java.io.File
import java.io.FileNotFoundException
import java.util.concurrent.ConcurrentHashMap

/**
 * Loads word lists off the main thread: a downloaded pack (files/packs/<language>.tsv) when present,
 * otherwise the one bundled in the app. Languages with neither have no local suggestions, which the
 * language matrix states.
 */
class DictionaryRepository(
    private val assets: AssetManager,
    private val packsDir: File,
    private val scope: CoroutineScope,
) {
    private class Loaded(val dictionary: WordDictionary, val engine: SuggestionEngine)

    private val loads = ConcurrentHashMap<String, Deferred<Loaded?>>()

    fun preload(language: String) {
        loads.computeIfAbsent(language) { scope.async(Dispatchers.Default) { load(language) } }
    }

    /** Waits for [language]'s engine to load (null when there's no dictionary for it). */
    suspend fun awaitEngine(language: String): SuggestionEngine? {
        preload(language)
        return runCatching { loads[language]?.await()?.engine }.getOrNull()
    }

    /** The engine for [language] once loaded, or null while loading or when none exists. */
    fun engine(language: String): SuggestionEngine? = loaded(language)?.engine

    /** Engines for every language in [languages] that has a dictionary, active language first. */
    fun engines(languages: List<String>): List<Pair<String, SuggestionEngine>> =
        languages.mapNotNull { language -> engine(language)?.let { language to it } }

    fun isCommonWord(word: String, language: String): Boolean? = loaded(language)?.dictionary?.contains(word)

    fun retainOnly(languages: Collection<String>) {
        loads.keys.filter { it !in languages }.forEach { loads.remove(it)?.cancel() }
    }

    /** Drops a cached dictionary so the next use picks up a newly installed or removed pack. */
    fun invalidate(language: String) {
        loads.remove(language)?.cancel()
        preload(language)
    }

    fun packFile(language: String) = File(packsDir, "$language.tsv")

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private fun loaded(language: String): Loaded? {
        val deferred = loads[language] ?: run { preload(language); return null }
        return if (deferred.isCompleted && !deferred.isCancelled) deferred.getCompleted() else null
    }

    private fun load(language: String): Loaded? {
        val dictionary = try {
            val pack = packFile(language)
            if (pack.isFile) pack.bufferedReader().useLines { WordDictionary.parse(it) }
            else assets.open("dict/$language.tsv").bufferedReader().useLines { WordDictionary.parse(it) }
        } catch (_: FileNotFoundException) {
            return null
        }
        return Loaded(dictionary, SuggestionEngine(dictionary, CostModel(KeyboardLayouts.letterRows(language))))
    }
}
