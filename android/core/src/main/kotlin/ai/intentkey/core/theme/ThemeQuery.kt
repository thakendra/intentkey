package ai.intentkey.core.theme

import java.util.Locale

enum class ThemeSort {
    /** Most installs first; themes without counts last. */
    POPULAR,
    /** Highest average rating first; themes without ratings last. */
    TOP_RATED,
    NEWEST,
}

/** What the user asked Theme Studio to show. A null [category] means All. */
data class ThemeQuery(
    val text: String = "",
    val category: ThemeCategory? = null,
    val sort: ThemeSort = ThemeSort.NEWEST,
    val freeOnly: Boolean = false,
    /** Only themes usable without internet right now (installed or bundled with the app). */
    val offlineOnly: Boolean = false,
)

object ThemeSearch {

    /**
     * Applies [query] to [listings]. Search matches the theme name, the creator and the category
     * name, ignoring case and accents.
     */
    fun apply(listings: List<ThemeListing>, query: ThemeQuery, availableOffline: (String) -> Boolean): List<ThemeListing> {
        val terms = normalize(query.text).split(' ').filter { it.isNotBlank() }
        val filtered = listings.filter { listing ->
            (query.category == null || listing.spec.category == query.category) &&
                (!query.freeOnly || listing.price == ThemePrice.FREE) &&
                (!query.offlineOnly || availableOffline(listing.id)) &&
                terms.all { term -> haystack(listing).contains(term) }
        }
        return when (query.sort) {
            ThemeSort.POPULAR -> filtered.sortedWith(
                compareByDescending<ThemeListing> { it.installs ?: -1L }.thenByDescending { it.publishedAt }.thenBy { it.spec.name },
            )
            ThemeSort.TOP_RATED -> filtered.sortedWith(
                compareByDescending<ThemeListing> { if ((it.ratingCount ?: 0) > 0) it.ratingAverage ?: -1.0 else -1.0 }
                    .thenByDescending { it.ratingCount ?: 0 }
                    .thenBy { it.spec.name },
            )
            ThemeSort.NEWEST -> filtered.sortedWith(compareByDescending<ThemeListing> { it.publishedAt }.thenBy { it.spec.name })
        }
    }

    /** Whether any listing has the data a sort needs; sorts without data are shown as unavailable. */
    fun hasData(listings: List<ThemeListing>, sort: ThemeSort): Boolean = when (sort) {
        ThemeSort.POPULAR -> listings.any { (it.installs ?: 0) > 0 }
        ThemeSort.TOP_RATED -> listings.any { (it.ratingCount ?: 0) > 0 }
        ThemeSort.NEWEST -> true
    }

    private fun haystack(listing: ThemeListing) =
        normalize(listOf(listing.spec.name, listing.spec.creator, listing.spec.category.name).joinToString(" "))

    private fun normalize(text: String): String =
        java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ") // "glass." and "glass" search alike
            .lowercase(Locale.ROOT)
            .trim()
}
