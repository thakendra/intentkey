package ai.intentkey.ui.themes

import ai.intentkey.R
import ai.intentkey.appGraph
import ai.intentkey.core.theme.ThemeCategory
import ai.intentkey.core.theme.ThemeListing
import ai.intentkey.core.theme.ThemePrice
import ai.intentkey.core.theme.ThemeProblem
import ai.intentkey.core.theme.ThemeQuery
import ai.intentkey.core.theme.ThemeSearch
import ai.intentkey.core.theme.ThemeSort
import ai.intentkey.core.theme.ThemeSpec
import ai.intentkey.data.CatalogOrigin
import ai.intentkey.data.DEFAULT_THEME_ID
import ai.intentkey.data.ThemeMode
import ai.intentkey.data.ThemeResult
import ai.intentkey.ime.KeyboardPalette
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import java.util.Locale

private enum class StudioTab { DISCOVER, INSTALLED, FAVORITES }

/** One theme on screen: a catalog listing, an installed theme, or the built-in Default. */
private data class StudioItem(val id: String, val listing: ThemeListing?, val spec: ThemeSpec?) {
    val isDefault get() = id == DEFAULT_THEME_ID
}

@Composable
fun ThemeStudioScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val graph = context.appGraph
    val themes = graph.themes
    val catalog by themes.catalog.collectAsStateWithLifecycle()
    val installed by themes.installed.collectAsStateWithLifecycle()
    val settings by graph.settings.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    var tab by rememberSaveable { mutableStateOf(StudioTab.DISCOVER) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var text by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf<ThemeCategory?>(null) }
    var sort by rememberSaveable { mutableStateOf(ThemeSort.NEWEST) }
    var freeOnly by rememberSaveable { mutableStateOf(false) }
    var offlineOnly by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(emptySet<String>()) }

    LaunchedEffect(Unit) { if (!catalog.loading) themes.refresh() }

    val applied = settings?.themeId ?: DEFAULT_THEME_ID
    val favorites = settings?.favoriteThemes.orEmpty()
    val systemDark = isSystemInDarkTheme()
    val defaultPalette = run {
        val dark = when (settings?.theme) { ThemeMode.DARK -> true; ThemeMode.LIGHT -> false; else -> systemDark }
        if (dark) KeyboardPalette.dark(settings?.highContrast == true) else KeyboardPalette.light(settings?.highContrast == true)
    }

    // Listings known to the app: the catalog, plus installed themes the catalog no longer lists.
    val known: List<ThemeListing> = remember(catalog, installed) {
        catalog.listings + installed.values.filter { spec -> catalog.listings.none { it.id == spec.id } }.map { ThemeListing(spec = it) }
    }
    val query = ThemeQuery(text, category, sort, freeOnly, offlineOnly)
    val items: List<StudioItem> = remember(known, installed, favorites, tab, text, category, sort, freeOnly, offlineOnly, catalog.origin) {
        val pool = when (tab) {
            StudioTab.DISCOVER -> catalog.listings
            StudioTab.INSTALLED -> known.filter { it.id in installed }
            StudioTab.FAVORITES -> known.filter { it.id in favorites }
        }
        val found = ThemeSearch.apply(pool, query, themes::availableOffline).map { StudioItem(it.id, it, installed[it.id] ?: it.spec) }
        // Default is built in, free and always available offline, so only search and categories hide it.
        val showDefault = tab == StudioTab.INSTALLED && category == null &&
            (text.isBlank() || "default".contains(text.trim().lowercase(Locale.ROOT)))
        if (showDefault) listOf(StudioItem(DEFAULT_THEME_ID, null, null)) + found else found
    }

    fun install(listing: ThemeListing, applyAfter: Boolean = false) {
        if (listing.id in busy) return
        busy = busy + listing.id
        scope.launch {
            val result = themes.install(listing)
            busy = busy - listing.id
            when (result) {
                ThemeResult.Done -> {
                    if (applyAfter) {
                        themes.apply(listing.id)
                        snackbar.showSnackbar(context.getString(R.string.studio_applied, listing.spec.name))
                    } else {
                        val action = snackbar.showSnackbar(
                            context.getString(R.string.studio_installed_named, listing.spec.name),
                            actionLabel = context.getString(R.string.studio_apply),
                            duration = SnackbarDuration.Short,
                        )
                        if (action == SnackbarResult.ActionPerformed) themes.apply(listing.id)
                    }
                }
                else -> {
                    val retry = snackbar.showSnackbar(
                        context.getString(errorText(result)),
                        actionLabel = if (result == ThemeResult.Offline || result == ThemeResult.Failed) context.getString(R.string.studio_retry) else null,
                        duration = SnackbarDuration.Long,
                    )
                    if (retry == SnackbarResult.ActionPerformed) install(listing, applyAfter)
                }
            }
        }
    }

    fun apply(id: String) = scope.launch {
        if (themes.apply(id)) {
            val name = if (id == DEFAULT_THEME_ID) context.getString(R.string.studio_default_name) else installed[id]?.name ?: id
            snackbar.showSnackbar(context.getString(R.string.studio_applied, name))
        }
    }

    Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 158.dp),
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Header(onBack, searching, onSearch = { searching = !searching; if (!searching) text = "" })
            }
            if (searching) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it.take(60) },
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Filled.Search, null) },
                        trailingIcon = if (text.isNotEmpty()) {
                            { IconButton(onClick = { text = "" }) { Icon(Icons.Filled.Close, stringResource(R.string.studio_clear_search)) } }
                        } else null,
                        placeholder = { Text(stringResource(R.string.studio_search_hint)) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                PrimaryTabRow(selectedTabIndex = tab.ordinal, containerColor = MaterialTheme.colorScheme.background) {
                    StudioTab.entries.forEach { t ->
                        Tab(
                            selected = tab == t,
                            onClick = { tab = t },
                            text = {
                                Text(
                                    stringResource(
                                        when (t) {
                                            StudioTab.DISCOVER -> R.string.studio_tab_discover
                                            StudioTab.INSTALLED -> R.string.studio_tab_installed
                                            StudioTab.FAVORITES -> R.string.studio_tab_favorites
                                        },
                                    ),
                                )
                            },
                        )
                    }
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Controls(
                    category = category, onCategory = { category = it },
                    sort = sort, onSort = { sort = it },
                    sortAvailable = { ThemeSearch.hasData(known, it) },
                    freeOnly = freeOnly, onFreeOnly = { freeOnly = it },
                    offlineOnly = offlineOnly, onOfflineOnly = { offlineOnly = it },
                )
            }
            if (tab == StudioTab.DISCOVER) {
                when (catalog.origin) {
                    CatalogOrigin.SAVED -> item(span = { GridItemSpan(maxLineSpan) }) {
                        Banner(stringResource(R.string.studio_banner_saved), retry = { scope.launch { themes.refresh() } })
                    }
                    CatalogOrigin.SAMPLE -> item(span = { GridItemSpan(maxLineSpan) }) {
                        Banner(stringResource(R.string.studio_banner_sample), retry = { scope.launch { themes.refresh() } })
                    }
                    else -> Unit
                }
            }
            when {
                tab == StudioTab.DISCOVER && catalog.loading && catalog.listings.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                }
                tab == StudioTab.DISCOVER && !catalog.loading && catalog.origin != null && catalog.listings.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }) {
                    Empty(stringResource(R.string.studio_error_title), stringResource(R.string.studio_error_body)) {
                        TextButton(onClick = { scope.launch { themes.refresh() } }) { Text(stringResource(R.string.studio_retry)) }
                    }
                }
                items.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }) {
                    val (title, body) = when {
                        text.isNotBlank() || category != null || freeOnly || offlineOnly ->
                            stringResource(R.string.studio_empty_search_title) to stringResource(R.string.studio_empty_search_body)
                        tab == StudioTab.FAVORITES -> stringResource(R.string.studio_empty_favorites_title) to stringResource(R.string.studio_empty_favorites_body)
                        else -> stringResource(R.string.studio_empty_installed_title) to stringResource(R.string.studio_empty_installed_body)
                    }
                    Empty(title, body) {}
                }
                else -> items(items, key = { it.id }) { item ->
                    ThemeCard(
                        item = item,
                        palette = item.spec?.let(KeyboardPalette::fromTheme) ?: defaultPalette,
                        installed = themes.isInstalled(item.id),
                        applied = applied == item.id,
                        favorite = item.id in favorites,
                        busy = item.id in busy,
                        onOpen = { selected = item.id },
                        onFavorite = { scope.launch { themes.toggleFavorite(item.id) } },
                        onInstall = { item.listing?.let { install(it) } },
                        onApply = { apply(item.id) },
                    )
                }
            }
        }
    }

    selected?.let { id ->
        val item = when (id) {
            DEFAULT_THEME_ID -> StudioItem(id, null, null)
            else -> known.firstOrNull { it.id == id }?.let { StudioItem(id, it, installed[id] ?: it.spec) }
        }
        if (item == null) {
            selected = null
        } else {
            ThemeDetailSheet(
                item = item,
                palette = item.spec?.let(KeyboardPalette::fromTheme) ?: defaultPalette,
                installed = themes.isInstalled(id),
                applied = applied == id,
                favorite = id in favorites,
                busy = id in busy,
                canRate = catalog.origin == CatalogOrigin.COMMUNITY && id in installed,
                highContrast = settings?.highContrast == true,
                onDismiss = { selected = null },
                onFavorite = { scope.launch { themes.toggleFavorite(id) } },
                onInstall = { item.listing?.let { install(it, applyAfter = true) } },
                onApply = { apply(id) },
                onUninstall = {
                    scope.launch {
                        val name = installed[id]?.name ?: id
                        if (themes.uninstall(id)) {
                            selected = null
                            snackbar.showSnackbar(context.getString(R.string.studio_uninstalled, name))
                        }
                    }
                },
                onRate = { stars ->
                    scope.launch {
                        val result = themes.rate(id, stars)
                        snackbar.showSnackbar(context.getString(if (result == ThemeResult.Done) R.string.studio_rated else errorText(result)))
                    }
                },
            )
        }
    }
}

private fun errorText(result: ThemeResult): Int = when (result) {
    ThemeResult.Offline -> R.string.studio_error_offline
    ThemeResult.PremiumUnavailable -> R.string.studio_premium_soon
    is ThemeResult.Rejected -> when (result.problem) {
        ThemeProblem.NEEDS_NEWER_APP, ThemeProblem.UNSUPPORTED_SCHEMA -> R.string.studio_error_update
        else -> R.string.studio_error_invalid
    }
    else -> R.string.studio_error_failed
}

@Composable
private fun Header(onBack: () -> Unit, searching: Boolean, onSearch: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onSearch) {
                Icon(if (searching) Icons.Filled.Close else Icons.Filled.Search, stringResource(if (searching) R.string.studio_close_search else R.string.studio_search))
            }
        }
        Text(
            stringResource(R.string.studio_title),
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.padding(horizontal = 4.dp).semantics { heading() },
        )
        Text(
            stringResource(R.string.studio_subtitle),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 8.dp),
        )
    }
}

@Composable
private fun Controls(
    category: ThemeCategory?, onCategory: (ThemeCategory?) -> Unit,
    sort: ThemeSort, onSort: (ThemeSort) -> Unit, sortAvailable: (ThemeSort) -> Boolean,
    freeOnly: Boolean, onFreeOnly: (Boolean) -> Unit,
    offlineOnly: Boolean, onOfflineOnly: (Boolean) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
            item {
                FilterChip(selected = category == null, onClick = { onCategory(null) }, label = { Text(stringResource(R.string.studio_category_all)) })
            }
            items(ThemeCategory.entries) { c ->
                FilterChip(selected = category == c, onClick = { onCategory(if (category == c) null else c) }, label = { Text(stringResource(categoryLabel(c))) })
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            item {
                var open by remember { mutableStateOf(false) }
                Box {
                    FilterChip(
                        selected = false,
                        onClick = { open = true },
                        leadingIcon = { Icon(Icons.Filled.SwapVert, null, Modifier.size(18.dp)) },
                        label = { Text(stringResource(sortLabel(sort))) },
                    )
                    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                        ThemeSort.entries.forEach { option ->
                            val available = sortAvailable(option)
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(stringResource(sortLabel(option)))
                                        if (!available) Text(stringResource(R.string.studio_sort_no_data), style = MaterialTheme.typography.bodySmall)
                                    }
                                },
                                enabled = available,
                                trailingIcon = if (option == sort) { { Icon(Icons.Filled.Check, null) } } else null,
                                onClick = { onSort(option); open = false },
                            )
                        }
                    }
                }
            }
            item { FilterChip(selected = freeOnly, onClick = { onFreeOnly(!freeOnly) }, label = { Text(stringResource(R.string.studio_filter_free)) }) }
            item { FilterChip(selected = offlineOnly, onClick = { onOfflineOnly(!offlineOnly) }, label = { Text(stringResource(R.string.studio_filter_offline)) }) }
        }
    }
}

@Composable
private fun Banner(text: String, retry: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(14.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.CloudOff, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            TextButton(onClick = retry) { Text(stringResource(R.string.studio_retry)) }
        }
    }
}

@Composable
private fun Empty(title: String, body: String, action: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 40.dp, horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Filled.Palette, null, tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(40.dp))
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        action()
    }
}

@Composable
private fun ThemeCard(
    item: StudioItem,
    palette: KeyboardPalette,
    installed: Boolean,
    applied: Boolean,
    favorite: Boolean,
    busy: Boolean,
    onOpen: () -> Unit,
    onFavorite: () -> Unit,
    onInstall: () -> Unit,
    onApply: () -> Unit,
) {
    val name = item.spec?.name ?: stringResource(R.string.studio_default_name)
    val creator = item.spec?.creator ?: stringResource(R.string.studio_built_in)
    Card(
        onClick = onOpen,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(10.dp)) {
            KeyboardPreview(palette, rowHeight = 19.dp, description = stringResource(R.string.studio_preview_of, name), onClick = onOpen)
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    CreatorLine(creator, item.listing?.creatorVerified == true)
                }
                if (!item.isDefault) {
                    IconButton(onClick = onFavorite, modifier = Modifier.size(36.dp)) {
                        Icon(
                            if (favorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                            stringResource(if (favorite) R.string.studio_unfavorite else R.string.studio_favorite, name),
                            tint = if (favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            MetaLine(item.listing, item.isDefault)
            Spacer(Modifier.height(8.dp))
            ActionButton(item.listing, item.isDefault, installed, applied, busy, onInstall, onApply, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun CreatorLine(creator: String, verified: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(creator, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (verified) {
            Spacer(Modifier.width(4.dp))
            Icon(Icons.Filled.Verified, stringResource(R.string.studio_verified), tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
        }
    }
}

/** Rating, installs and price: statistics only when the catalog has real ones. */
@Composable
private fun MetaLine(listing: ThemeListing?, isDefault: Boolean) {
    val parts = buildList {
        if (listing != null && (listing.ratingCount ?: 0) > 0) add("★ " + String.format(Locale.getDefault(), "%.1f", listing.ratingAverage ?: 0.0) + " (" + listing.ratingCount + ")")
        val installs = listing?.installs ?: 0
        if (installs == 1L) add(stringResource(R.string.studio_installs_one))
        else if (installs > 1) add(stringResource(R.string.studio_installs, compact(installs)))
        add(
            when {
                isDefault -> stringResource(R.string.studio_built_in_short)
                listing?.price == ThemePrice.PREMIUM -> stringResource(R.string.studio_premium)
                else -> stringResource(R.string.studio_free)
            },
        )
    }
    Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
}

@Composable
private fun ActionButton(
    listing: ThemeListing?, isDefault: Boolean, installed: Boolean, applied: Boolean, busy: Boolean,
    onInstall: () -> Unit, onApply: () -> Unit, modifier: Modifier = Modifier,
) {
    when {
        applied -> FilledTonalButton(onClick = {}, enabled = false, modifier = modifier) {
            Icon(Icons.Filled.Check, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.studio_applied_label))
        }
        isDefault || installed -> FilledTonalButton(onClick = onApply, modifier = modifier) { Text(stringResource(R.string.studio_apply)) }
        listing?.price == ThemePrice.PREMIUM -> OutlinedButton(onClick = {}, enabled = false, modifier = modifier) { Text(stringResource(R.string.studio_premium_button)) }
        busy -> OutlinedButton(onClick = {}, enabled = false, modifier = modifier) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.studio_installing))
        }
        else -> Button(onClick = onInstall, modifier = modifier) { Text(stringResource(R.string.studio_install)) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ThemeDetailSheet(
    item: StudioItem,
    palette: KeyboardPalette,
    installed: Boolean,
    applied: Boolean,
    favorite: Boolean,
    busy: Boolean,
    canRate: Boolean,
    highContrast: Boolean,
    onDismiss: () -> Unit,
    onFavorite: () -> Unit,
    onInstall: () -> Unit,
    onApply: () -> Unit,
    onUninstall: () -> Unit,
    onRate: (Int) -> Unit,
) {
    val listing = item.listing
    val spec = item.spec
    val name = spec?.name ?: stringResource(R.string.studio_default_name)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding(),
        ) {
            KeyboardPreview(palette, rowHeight = 38.dp, description = stringResource(R.string.studio_preview_of, name), modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(name, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
                    CreatorLine(spec?.creator ?: stringResource(R.string.studio_built_in), listing?.creatorVerified == true)
                }
                if (!item.isDefault) {
                    IconButton(onClick = onFavorite) {
                        Icon(
                            if (favorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                            stringResource(if (favorite) R.string.studio_unfavorite else R.string.studio_favorite, name),
                            tint = if (favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                spec?.description?.takeIf { it.isNotBlank() } ?: stringResource(if (item.isDefault) R.string.studio_default_description else R.string.studio_no_description),
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(16.dp))
            Fact(stringResource(R.string.studio_fact_rating), when {
                listing != null && (listing.ratingCount ?: 0) > 0 ->
                    stringResource(R.string.studio_rating_value, String.format(Locale.getDefault(), "%.1f", listing.ratingAverage ?: 0.0), listing.ratingCount ?: 0)
                else -> stringResource(R.string.studio_no_ratings)
            })
            Fact(stringResource(R.string.studio_fact_price), when {
                item.isDefault -> stringResource(R.string.studio_built_in_short)
                listing?.price == ThemePrice.PREMIUM -> stringResource(R.string.studio_premium_soon)
                else -> stringResource(R.string.studio_free)
            })
            Fact(stringResource(R.string.studio_fact_category), spec?.let { stringResource(categoryLabel(it.category)) } ?: stringResource(R.string.studio_category_all))
            Fact(stringResource(R.string.studio_fact_compatibility), stringResource(R.string.studio_compatibility_value))
            if ((listing?.bytes ?: 0) > 0) Fact(stringResource(R.string.studio_fact_size), stringResource(R.string.studio_size_value, ((listing!!.bytes + 1023) / 1024).toInt()))
            Fact(stringResource(R.string.studio_fact_offline), stringResource(if (installed) R.string.studio_offline_installed else R.string.studio_offline_value))
            if (highContrast && !item.isDefault) {
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.studio_high_contrast_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (canRate) {
                Spacer(Modifier.height(16.dp))
                Text(stringResource(R.string.studio_rate_title), style = MaterialTheme.typography.titleSmall)
                Row {
                    (1..5).forEach { stars ->
                        IconButton(onClick = { onRate(stars) }) {
                            Icon(Icons.Filled.StarBorder, stringResource(R.string.studio_rate_stars, stars), tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                Text(stringResource(R.string.studio_rate_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (installed && !item.isDefault) {
                    OutlinedButton(onClick = onUninstall, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.studio_uninstall)) }
                }
                ActionButton(listing, item.isDefault, installed, applied, busy, onInstall, onApply, Modifier.weight(1f).heightIn(min = 48.dp))
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Fact(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(120.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

private fun compact(n: Long): String = when {
    n >= 1_000_000 -> String.format(Locale.getDefault(), "%.1fM", n / 1_000_000.0)
    n >= 1_000 -> String.format(Locale.getDefault(), "%.1fk", n / 1_000.0)
    else -> n.toString()
}

private fun sortLabel(sort: ThemeSort) = when (sort) {
    ThemeSort.POPULAR -> R.string.studio_sort_popular
    ThemeSort.TOP_RATED -> R.string.studio_sort_top_rated
    ThemeSort.NEWEST -> R.string.studio_sort_newest
}

fun categoryLabel(category: ThemeCategory) = when (category) {
    ThemeCategory.MINIMAL -> R.string.studio_category_minimal
    ThemeCategory.DARK -> R.string.studio_category_dark
    ThemeCategory.AMOLED -> R.string.studio_category_amoled
    ThemeCategory.NEON -> R.string.studio_category_neon
    ThemeCategory.NATURE -> R.string.studio_category_nature
    ThemeCategory.GRADIENT -> R.string.studio_category_gradient
    ThemeCategory.GLASS -> R.string.studio_category_glass
    ThemeCategory.PRODUCTIVITY -> R.string.studio_category_productivity
    ThemeCategory.GAMING -> R.string.studio_category_gaming
}
