package ai.intentkey.ui.subscription

import ai.intentkey.BuildConfig
import ai.intentkey.R
import ai.intentkey.appGraph
import ai.intentkey.billing.BillingState
import ai.intentkey.ui.components.BodyText
import ai.intentkey.ui.components.InfoCard
import ai.intentkey.ui.components.ScreenScaffold
import ai.intentkey.ui.openUrl
import android.app.Activity
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun SubscriptionScreen(onBack: () -> Unit, enabled: Boolean, productId: String? = null) {
    val context = LocalContext.current
    val graph = context.appGraph
    val data by graph.privateData.state.collectAsStateWithLifecycle()
    val free = data?.serviceConfig?.freeDailyActions ?: 30
    val plus = data?.serviceConfig?.plusDailyActions ?: 500

    ScreenScaffold(title = stringResource(R.string.sub_title), onBack = onBack) {
        InfoCard(title = stringResource(R.string.sub_free_title), body = stringResource(R.string.sub_free_items, free))
        InfoCard(title = stringResource(R.string.sub_plus_title), body = stringResource(R.string.sub_plus_items, plus))
        if (!enabled) {
            BodyText(stringResource(R.string.sub_unavailable))
            return@ScreenScaffold
        }
        val billing = graph.billing
        LaunchedEffect(productId) { billing.connect(productId ?: BuildConfig.PLUS_PRODUCT_ID) }
        val state by billing.state.collectAsStateWithLifecycle()
        when (val s = state) {
            is BillingState.Ready -> s.offers.forEach { offer ->
                val period = periodText(offer.billingPeriod)
                val price = stringResource(R.string.sub_price, offer.formattedPrice, period)
                if (offer.trialPeriod != null) BodyText(stringResource(R.string.sub_trial, periodText(offer.trialPeriod), price))
                Button(
                    onClick = { (context as? Activity)?.let { billing.launch(it, offer) } },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.sub_subscribe) + " · " + price) }
            }
            BillingState.Pending -> BodyText(stringResource(R.string.sub_pending))
            is BillingState.Active -> BodyText(stringResource(R.string.sub_active, s.expiresAt ?: ""))
            BillingState.VerifyFailed -> BodyText(stringResource(R.string.sub_verify_failed))
            BillingState.NothingToRestore -> BodyText(stringResource(R.string.sub_restored_none))
            BillingState.Unavailable -> BodyText(stringResource(R.string.sub_error))
            BillingState.Connecting, BillingState.Disabled -> Unit
        }
        BodyText(stringResource(R.string.sub_renewal), muted = true)
        BodyText(stringResource(R.string.sub_privacy_note), muted = true)
        OutlinedButton(onClick = billing::restore) { Text(stringResource(R.string.sub_restore)) }
        OutlinedButton(onClick = {
            context.openUrl("https://play.google.com/store/account/subscriptions?sku=${BuildConfig.PLUS_PRODUCT_ID}&package=${context.packageName}")
        }) { Text(stringResource(R.string.sub_manage)) }
    }
}

@Composable
private fun periodText(iso: String): String {
    val match = Regex("""P(\d+)([DWMY])""").matchEntire(iso) ?: return iso
    val count = match.groupValues[1].toInt()
    return when (match.groupValues[2]) {
        "D" -> if (count == 1) stringResource(R.string.period_day) else stringResource(R.string.period_n_days, count)
        "W" -> if (count == 1) stringResource(R.string.period_week) else stringResource(R.string.period_n_weeks, count)
        "M" -> if (count == 1) stringResource(R.string.period_month) else stringResource(R.string.period_n_months, count)
        else -> stringResource(R.string.period_year)
    }
}
