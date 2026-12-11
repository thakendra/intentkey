package ai.intentkey.core.theme

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A keyboard theme: declarative data only. Themes never carry code, scripts, fonts, sounds or
 * images; the renderer draws them from these values. Every field is validated by [ThemeValidator]
 * before a theme is installed or previewed.
 */
@Serializable
data class ThemeSpec(
    /** Format version; only [ThemeValidator.SCHEMA] is accepted. */
    val schema: Int,
    /** Lowercase letters, digits and dashes, 3–40 characters. */
    val id: String,
    val version: Int,
    val name: String,
    val creator: String,
    val category: ThemeCategory,
    val description: String = "",
    /** Whether the theme is dark: drives panel colors and the preview's surroundings. */
    val dark: Boolean,
    val colors: ThemeColors,
    val shape: ThemeShape = ThemeShape(),
    val typography: ThemeTypography = ThemeTypography(),
    /** Oldest IntentKey theme renderer that can draw this theme. */
    val minRenderer: Int = 1,
)

/** Colors as #RRGGBB or #AARRGGBB. */
@Serializable
data class ThemeColors(
    /** One color, or 2–3 stops of a top-to-bottom gradient. */
    val background: List<String>,
    val key: String,
    val keyPressed: String,
    val specialKey: String,
    val specialKeyPressed: String,
    val label: String,
    val hint: String,
    val accent: String,
    val onAccent: String,
    val keyBorder: String = "#00000000",
)

@Serializable
data class ThemeShape(
    /** Key corner radius in dp, 0–20. */
    val cornerRadius: Int = 7,
    /** Key border width in dp, 0–3. */
    val borderWidth: Int = 0,
    /** 0 none, 1 soft, 2 raised. */
    val shadow: Int = 0,
)

@Serializable
data class ThemeTypography(val weight: LabelWeight = LabelWeight.REGULAR)

@Serializable
enum class LabelWeight {
    @SerialName("regular") REGULAR,
    @SerialName("medium") MEDIUM,
    @SerialName("bold") BOLD,
}

@Serializable
enum class ThemeCategory {
    @SerialName("minimal") MINIMAL,
    @SerialName("dark") DARK,
    @SerialName("amoled") AMOLED,
    @SerialName("neon") NEON,
    @SerialName("nature") NATURE,
    @SerialName("gradient") GRADIENT,
    @SerialName("glass") GLASS,
    @SerialName("productivity") PRODUCTIVITY,
    @SerialName("gaming") GAMING,
}

@Serializable
enum class ThemePrice {
    @SerialName("free") FREE,
    @SerialName("premium") PREMIUM,
}

/**
 * A catalog entry. Statistics are null when the catalog has none; the UI shows them only when
 * present. [creatorVerified] is set by the catalog server, never by the theme file.
 */
@Serializable
data class ThemeListing(
    val spec: ThemeSpec,
    /** File name to download from the catalog; null for themes bundled with the app. */
    val file: String? = null,
    val bytes: Long = 0,
    val sha256: String? = null,
    val price: ThemePrice = ThemePrice.FREE,
    val installs: Long? = null,
    val ratingAverage: Double? = null,
    val ratingCount: Int? = null,
    val creatorVerified: Boolean = false,
    /** ISO date (yyyy-mm-dd) the theme was published. */
    val publishedAt: String = "",
) {
    val id: String get() = spec.id
}

@Serializable
data class ThemeCatalog(val themes: List<ThemeListing>)
