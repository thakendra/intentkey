package ai.intentkey.core.theme

import kotlinx.serialization.json.Json
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ThemeValidatorTest {

    private val valid = """
        {"schema":1,"id":"test-theme","version":1,"name":"Test","creator":"Someone","category":"dark","dark":true,
         "colors":{"background":["#101010"],"key":"#2A2A2A","keyPressed":"#3A3A3A","specialKey":"#1E1E1E",
           "specialKeyPressed":"#2E2E2E","label":"#F5F5F5","hint":"#B0B0B0","accent":"#7C9CFF","onAccent":"#0B1020"}}
    """.trimIndent()

    private fun check(json: String) = ThemeValidator.check(json.toByteArray())

    @Test
    fun `a well-formed theme is accepted with defaults filled in`() {
        val spec = assertIs<ThemeCheck.Valid>(check(valid)).spec
        assertEquals(7, spec.shape.cornerRadius)
        assertEquals(LabelWeight.REGULAR, spec.typography.weight)
    }

    @Test
    fun `every theme shipped with the backend and the app passes`() {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "backend/themes").isDirectory }
        val files = File(root, "backend/themes").listFiles { f -> f.extension == "json" && f.name != "catalog-meta.json" }!!
        assertEquals(10, files.size)
        files.forEach { file -> assertIs<ThemeCheck.Valid>(ThemeValidator.check(file.readBytes(), file.nameWithoutExtension), file.name) }
        val sample = Json.decodeFromString(ThemeCatalog.serializer(), File(root, "android/app/src/main/assets/themes/sample-catalog.json").readText())
        assertTrue(sample.themes.isNotEmpty())
        sample.themes.forEach { assertIs<ThemeCheck.Valid>(ThemeValidator.check(it.spec)) }
        assertTrue(sample.themes.all { it.installs == null && it.ratingCount == null && !it.creatorVerified }, "samples carry no statistics")
    }

    @Test
    fun `unknown fields, including a self-declared verified flag or a script, are refused`() {
        assertEquals(ThemeProblem.MALFORMED, (check(valid.replace("\"version\":1", "\"version\":1,\"verified\":true")) as ThemeCheck.Invalid).problem)
        assertEquals(ThemeProblem.MALFORMED, (check(valid.replace("\"version\":1", "\"version\":1,\"script\":\"alert(1)\"")) as ThemeCheck.Invalid).problem)
    }

    @Test
    fun `oversized, non-UTF-8 and malformed files are refused`() {
        assertEquals(ThemeProblem.TOO_LARGE, (ThemeValidator.check(ByteArray(ThemeValidator.MAX_BYTES + 1)) as ThemeCheck.Invalid).problem)
        assertEquals(ThemeProblem.NOT_TEXT, (ThemeValidator.check(byteArrayOf(0xC3.toByte(), 0x28)) as ThemeCheck.Invalid).problem)
        assertEquals(ThemeProblem.MALFORMED, (check("{not json") as ThemeCheck.Invalid).problem)
    }

    @Test
    fun `bad ids, colors, gradients and shapes are refused`() {
        assertEquals(ThemeProblem.BAD_ID, (check(valid.replace("test-theme", "../etc/passwd")) as ThemeCheck.Invalid).problem)
        assertEquals(ThemeProblem.BAD_COLOR, (check(valid.replace("\"#2A2A2A\"", "\"url(http://x)\"")) as ThemeCheck.Invalid).problem)
        assertEquals(ThemeProblem.BAD_GRADIENT, (check(valid.replace("[\"#101010\"]", "[\"#80101010\"]")) as ThemeCheck.Invalid).problem)
        assertEquals(ThemeProblem.BAD_GRADIENT, (check(valid.replace("[\"#101010\"]", "[\"#101010\",\"#111111\",\"#121212\",\"#131313\"]")) as ThemeCheck.Invalid).problem)
        assertEquals(ThemeProblem.BAD_SHAPE, (check(valid.replace("\"dark\":true", "\"dark\":true,\"shape\":{\"cornerRadius\":99}")) as ThemeCheck.Invalid).problem)
        assertEquals(ThemeProblem.UNSUPPORTED_SCHEMA, (check(valid.replace("\"schema\":1", "\"schema\":2")) as ThemeCheck.Invalid).problem)
        assertEquals(ThemeProblem.NEEDS_NEWER_APP, (check(valid.replace("\"dark\":true", "\"dark\":true,\"minRenderer\":9")) as ThemeCheck.Invalid).problem)
    }

    @Test
    fun `unreadable labels are refused`() {
        val lowContrast = valid.replace("\"label\":\"#F5F5F5\"", "\"label\":\"#3A3A3A\"")
        assertEquals(ThemeProblem.LOW_CONTRAST, (check(lowContrast) as ThemeCheck.Invalid).problem)
    }

    @Test
    fun `a downloaded file must be the theme the catalog promised`() {
        assertEquals(ThemeProblem.ID_MISMATCH, (ThemeValidator.check(valid.toByteArray(), expectedId = "other-theme") as ThemeCheck.Invalid).problem)
    }
}

class ThemeSearchTest {

    private fun listing(id: String, name: String, creator: String, category: ThemeCategory, installs: Long? = null,
                        rating: Double? = null, ratings: Int? = null, date: String = "2026-01-01", price: ThemePrice = ThemePrice.FREE) =
        ThemeListing(
            spec = ThemeSpec(1, id, 1, name, creator, category, dark = true,
                colors = ThemeColors(listOf("#000000"), "#111111", "#222222", "#111111", "#222222", "#FFFFFF", "#AAAAAA", "#22D3EE", "#000000")),
            price = price, installs = installs, ratingAverage = rating, ratingCount = ratings, publishedAt = date,
        )

    private val all = listOf(
        listing("a", "Midnight Neon", "Aurora Labs", ThemeCategory.NEON, installs = 40, rating = 4.2, ratings = 10, date = "2026-03-01"),
        listing("b", "Forest Moss", "Café Studio", ThemeCategory.NATURE, installs = 90, date = "2026-01-01"),
        listing("c", "Deep Ocean", "Aurora Labs", ThemeCategory.GRADIENT, rating = 4.8, ratings = 3, date = "2026-02-01", price = ThemePrice.PREMIUM),
    )

    @Test
    fun `search matches name, creator and category, ignoring case and accents`() {
        assertEquals(listOf("a"), ThemeSearch.apply(all, ThemeQuery("neon"), { false }).map { it.id })
        assertEquals(setOf("a", "c"), ThemeSearch.apply(all, ThemeQuery("aurora"), { false }).map { it.id }.toSet())
        assertEquals(listOf("b"), ThemeSearch.apply(all, ThemeQuery("cafe"), { false }).map { it.id })
        assertEquals(listOf("b"), ThemeSearch.apply(all, ThemeQuery("NATURE"), { false }).map { it.id })
        assertEquals(listOf("a"), ThemeSearch.apply(all, ThemeQuery("neon."), { false }).map { it.id })
    }

    @Test
    fun `categories and filters narrow the list`() {
        assertEquals(listOf("c"), ThemeSearch.apply(all, ThemeQuery(category = ThemeCategory.GRADIENT), { false }).map { it.id })
        assertEquals(setOf("a", "b"), ThemeSearch.apply(all, ThemeQuery(freeOnly = true), { false }).map { it.id }.toSet())
        assertEquals(listOf("b"), ThemeSearch.apply(all, ThemeQuery(offlineOnly = true), { it == "b" }).map { it.id })
    }

    @Test
    fun `sorting uses real data and puts themes without data last`() {
        assertEquals(listOf("b", "a", "c"), ThemeSearch.apply(all, ThemeQuery(sort = ThemeSort.POPULAR), { false }).map { it.id })
        assertEquals(listOf("c", "a", "b"), ThemeSearch.apply(all, ThemeQuery(sort = ThemeSort.TOP_RATED), { false }).map { it.id })
        assertEquals(listOf("a", "c", "b"), ThemeSearch.apply(all, ThemeQuery(sort = ThemeSort.NEWEST), { false }).map { it.id })
        assertTrue(ThemeSearch.hasData(all, ThemeSort.TOP_RATED))
        val noStats = all.map { it.copy(installs = null, ratingCount = null, ratingAverage = null) }
        assertTrue(!ThemeSearch.hasData(noStats, ThemeSort.POPULAR) && !ThemeSearch.hasData(noStats, ThemeSort.TOP_RATED))
    }
}
