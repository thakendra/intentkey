package ai.intentkey.ui.usage

import ai.intentkey.BuildConfig
import ai.intentkey.R
import ai.intentkey.appGraph
import ai.intentkey.core.action.QuotaStatus
import ai.intentkey.ui.components.BodyText
import ai.intentkey.ui.components.InfoCard
import ai.intentkey.ui.components.NavRow
import ai.intentkey.ui.components.ScreenScaffold
import ai.intentkey.ui.components.SectionHeader
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * "Your AI usage": today's allowance from the service, and what this phone used in the last week.
 * The weekly counts are kept on the phone whether or not usage sharing is on.
 */
@Composable
fun UsageScreen(onBack: () -> Unit, onOpenSubscription: () -> Unit, onOpenPrivacy: () -> Unit) {
    val graph = LocalContext.current.appGraph
    val data by graph.privateData.state.collectAsStateWithLifecycle()
    val usage by graph.transforms.usage.collectAsStateWithLifecycle()
    val ledger by graph.usage.ledger.collectAsStateWithLifecycle()
    var loading by remember { mutableStateOf(true) }
    val consented = data?.cloudConsent != null
    LaunchedEffect(consented) {
        loading = true
        graph.transforms.refreshUsage()
        loading = false
    }

    ScreenScaffold(title = stringResource(R.string.usage_title), onBack = onBack) {
        SectionHeader(stringResource(R.string.usage_today))
        val today = usage
        when {
            !consented -> InfoCard(title = stringResource(R.string.usage_online_off_title), body = stringResource(R.string.usage_online_off_body), icon = Icons.Filled.CloudOff)
            today != null -> {
                Allowance(stringResource(R.string.usage_text_actions), today.text)
                Allowance(stringResource(R.string.usage_images), today.images)
                if (today.spendLimitReached) InfoCard(title = stringResource(R.string.error_spend_limit), icon = Icons.Filled.Insights)
                BodyText(stringResource(if (today.plan == "plus") R.string.usage_plan_plus else R.string.usage_plan_free), muted = true)
                if (today.plan != "plus" && BuildConfig.ENABLE_SUBSCRIPTIONS) {
                    Button(onClick = onOpenSubscription, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.usage_get_plus)) }
                }
            }
            loading -> BodyText(stringResource(R.string.usage_loading), muted = true)
            else -> BodyText(stringResource(R.string.usage_unavailable), muted = true)
        }

        SectionHeader(stringResource(R.string.usage_week))
        val totals = ledger.totals(graph.usage.today().minusDays(6)).entries.sortedByDescending { it.value.total }
        if (totals.isEmpty()) {
            BodyText(stringResource(R.string.usage_week_empty), muted = true)
        } else {
            val top = totals.first().value.total.coerceAtLeast(1)
            totals.forEach { (feature, count) ->
                val label = featureLabel(feature)
                val summary = if (count.failed == 0) stringResource(R.string.usage_feature_ok, count.ok) else stringResource(R.string.usage_feature_ok_failed, count.ok, count.failed)
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp).semantics(mergeDescendants = true) { contentDescription = "$label: $summary" }) {
                    Row(Modifier.fillMaxWidth()) {
                        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    LinearProgressIndicator(progress = { count.total.toFloat() / top }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                }
            }
            val all = totals.sumOf { it.value.total }
            val failed = totals.sumOf { it.value.failed }
            BodyText(androidx.compose.ui.res.pluralStringResource(R.plurals.usage_week_total, all, all, (100 * (all - failed)) / all), muted = true)
        }

        SectionHeader(stringResource(R.string.usage_privacy))
        BodyText(stringResource(R.string.usage_privacy_body), muted = true)
        NavRow(
            title = stringResource(if (data?.shareUsage == true) R.string.usage_sharing_on else R.string.usage_sharing_off),
            subtitle = stringResource(R.string.usage_sharing_change),
            icon = Icons.Filled.Shield,
            onClick = onOpenPrivacy,
        )
    }
}

@Composable
private fun Allowance(label: String, quota: QuotaStatus) {
    val used = (quota.limit - quota.remaining).coerceAtLeast(0)
    val resets = runCatching {
        Instant.parse(quota.resetsAt).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
    }.getOrNull()
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Text(stringResource(R.string.usage_used_of, used, quota.limit), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
        LinearProgressIndicator(progress = { if (quota.limit == 0) 1f else used.toFloat() / quota.limit }, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))
        Text(
            listOfNotNull(stringResource(R.string.usage_remaining, quota.remaining), resets?.let { stringResource(R.string.usage_resets, it) }).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun featureLabel(feature: String): String = stringResource(
    when (feature) {
        "fix" -> R.string.usage_feature_fix
        "clarify" -> R.string.usage_feature_clarify
        "shorten" -> R.string.usage_feature_shorten
        "warmer" -> R.string.usage_feature_warmer
        "direct" -> R.string.usage_feature_direct
        "formal" -> R.string.usage_feature_formal
        "simplify" -> R.string.usage_feature_simplify
        "translate" -> R.string.usage_feature_translate
        "clarity" -> R.string.usage_feature_clarity
        "tone" -> R.string.usage_feature_tone
        "cleanup" -> R.string.usage_feature_cleanup
        "transliterate" -> R.string.usage_feature_transliterate
        "reply" -> R.string.usage_feature_reply
        "compose" -> R.string.usage_feature_compose
        "ask" -> R.string.usage_feature_ask
        "plan" -> R.string.usage_feature_plan
        "research" -> R.string.usage_feature_research
        "study" -> R.string.usage_feature_study
        "image_ask" -> R.string.usage_feature_image_ask
        "image_generate" -> R.string.usage_feature_image_generate
        "theme" -> R.string.usage_feature_theme
        else -> R.string.usage_feature_other
    },
)
