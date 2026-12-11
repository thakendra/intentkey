package ai.intentkey.ui.privacy

import androidx.compose.foundation.verticalScroll
import ai.intentkey.BuildConfig
import ai.intentkey.R
import ai.intentkey.appGraph
import ai.intentkey.core.action.IntentAction
import ai.intentkey.core.local.LocalModels
import ai.intentkey.data.AuditType
import ai.intentkey.ime.ui.labelRes
import ai.intentkey.ui.components.BodyText
import ai.intentkey.ui.components.InfoCard
import ai.intentkey.ui.components.NavRow
import ai.intentkey.ui.components.ScreenScaffold
import ai.intentkey.ui.components.SectionHeader
import ai.intentkey.ui.components.SwitchRow
import ai.intentkey.ui.onboarding.PrivacyTable
import ai.intentkey.ui.openUrl
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.ListAlt
import androidx.compose.material.icons.filled.Shield
import ai.intentkey.ondevice.GeminiNano
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@Composable
fun PrivacyScreen(bottomBar: @Composable () -> Unit, onBack: (() -> Unit)?) {
    val context = LocalContext.current
    val graph = context.appGraph
    val data by graph.privateData.state.collectAsStateWithLifecycle()
    val managed by graph.managed.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var confirmLocal by remember { mutableStateOf(false) }
    var confirmServer by remember { mutableStateOf(false) }
    var showAudit by remember { mutableStateOf(false) }
    var showShared by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { graph.transforms.refreshConfig() }

    val msgLocal = stringResource(R.string.privacy_deleted_local)
    val msgServer = stringResource(R.string.privacy_deleted_server)
    val msgServerFailed = stringResource(R.string.privacy_delete_server_failed)
    val msgExported = stringResource(R.string.privacy_exported)

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri != null) scope.launch {
            val json = graph.privateData.exportJson(graph.settings.current)
            context.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray()) }
            graph.privateData.recordAudit(AuditType.DATA_EXPORTED)
            snackbar.showSnackbar(msgExported)
        }
    }
    val auditExporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri: Uri? ->
        if (uri != null) scope.launch {
            context.contentResolver.openOutputStream(uri)?.use { it.write(graph.privateData.auditCsv().toByteArray()) }
            snackbar.showSnackbar(msgExported)
        }
    }

    val current = data
    val consent = current?.cloudConsent
    val policy = current?.org?.policy
    val orgBlocks = managed.disableOnlineActions || policy?.onlineActions == ai.intentkey.core.action.OnlineActionsPolicy.DISABLED
    val zeroTraceForced = managed.requireZeroTrace || policy?.zeroTraceRequired == true
    val online = current?.onlineActionsOn == true && !orgBlocks
    val zeroTraceOn = online && (current?.zeroTrace == true || zeroTraceForced)
    val dateTime = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)

    ScreenScaffold(title = stringResource(R.string.nav_privacy), onBack = onBack, bottomBar = bottomBar, snackbar = snackbar) {
        InfoCard(
            title = stringResource(
                when {
                    current?.preferOnDevice == true -> R.string.privacy_mode_on_device
                    zeroTraceOn -> R.string.privacy_mode_zero_trace
                    online -> R.string.privacy_mode_online
                    consent != null && current.cloudPaused -> R.string.privacy_mode_paused
                    else -> R.string.privacy_mode_local
                },
            ),
            body = stringResource(if (online) R.string.privacy_mode_online_body else R.string.privacy_mode_local_body),
            icon = when {
                zeroTraceOn -> Icons.Filled.Shield
                online -> Icons.Filled.Cloud
                else -> Icons.Filled.CloudOff
            },
        )
        if (orgBlocks) BodyText(stringResource(R.string.privacy_org_blocks), muted = true)
        SwitchRow(
            title = stringResource(R.string.privacy_online_switch),
            subtitle = consent?.let { stringResource(R.string.privacy_consent_given, DateFormat.getDateInstance().format(Date(it.acceptedAtMillis))) },
            checked = consent != null,
            enabled = !orgBlocks,
            onCheckedChange = { on ->
                scope.launch {
                    if (on) {
                        val version = graph.privateData.current.serviceConfig?.processing?.policyVersion ?: "2026-10-20"
                        graph.privateData.grantConsent(version, System.currentTimeMillis())
                    } else {
                        graph.privateData.revokeConsent()
                    }
                }
            },
        )
        if (consent != null) {
            SwitchRow(
                title = stringResource(R.string.privacy_pause),
                subtitle = stringResource(R.string.privacy_pause_body),
                checked = current.cloudPaused,
                onCheckedChange = { scope.launch { graph.privateData.setPaused(it) } },
            )
        }
        SwitchRow(
            title = stringResource(R.string.privacy_zero_trace),
            subtitle = current?.serviceConfig?.zeroTrace?.note ?: stringResource(R.string.privacy_zero_trace_body),
            checked = (current?.zeroTrace == true) || zeroTraceForced,
            enabled = !zeroTraceForced,
            onCheckedChange = { scope.launch { graph.privateData.setZeroTrace(it) } },
        )
        if (zeroTraceForced) {
            // A locked switch says who locked it.
            BodyText(
                if (policy?.zeroTraceRequired == true) stringResource(R.string.privacy_zero_trace_required_org, current?.org?.name.orEmpty())
                else stringResource(R.string.privacy_zero_trace_required_managed),
                muted = true,
            )
        }
        SwitchRow(
            title = stringResource(R.string.privacy_on_device),
            subtitle = stringResource(
                R.string.privacy_on_device_body,
                LocalModels.capabilities.filter { it.shipped }.map { it.action }.distinct().joinToString(", ") { context.getString(it.labelRes()) },
            ),
            checked = current?.preferOnDevice == true,
            onCheckedChange = { scope.launch { graph.privateData.setPreferOnDevice(it) } },
        )
        GeminiNanoRow()
        SwitchRow(
            title = stringResource(R.string.privacy_online_speech),
            subtitle = stringResource(R.string.privacy_online_speech_body),
            checked = current?.allowOnlineSpeech == true,
            enabled = !managed.disableDictation,
            onCheckedChange = { scope.launch { graph.privateData.setAllowOnlineSpeech(it) } },
        )

        SectionHeader(stringResource(R.string.privacy_improve_title))
        SwitchRow(
            title = stringResource(R.string.privacy_share_usage),
            subtitle = stringResource(R.string.privacy_share_usage_body),
            checked = current?.shareUsage == true,
            enabled = !orgBlocks,
            onCheckedChange = { on -> scope.launch { graph.privateData.setShareUsage(on) } },
        )
        TextButton(onClick = { showShared = true }) { Text(stringResource(R.string.privacy_share_usage_preview)) }
        SwitchRow(
            title = stringResource(R.string.assistant_keep_history),
            subtitle = stringResource(R.string.assistant_keep_history_desc),
            checked = current?.keepChatHistory != false,
            onCheckedChange = { on ->
                scope.launch {
                    graph.privateData.setKeepChatHistory(on)
                    if (!on) graph.assistant.deleteSaved(clearCurrent = false)
                }
            },
        )

        SectionHeader(stringResource(R.string.privacy_what_sent_title))
        BodyText(stringResource(R.string.privacy_what_sent_body))
        SectionHeader(stringResource(R.string.privacy_processing_title))
        BodyText(current?.serviceConfig?.processing?.processors?.joinToString("\n") ?: stringResource(R.string.processor_default))
        SectionHeader(stringResource(R.string.privacy_retention_title))
        BodyText(current?.serviceConfig?.processing?.retention ?: stringResource(R.string.privacy_retention_default))

        SectionHeader(stringResource(R.string.privacy_receipts_title))
        val receipts = current?.receipts.orEmpty()
        if (receipts.isEmpty()) BodyText(stringResource(R.string.privacy_last_none), muted = true)
        receipts.take(10).forEach { r ->
            val action = IntentAction.fromWireId(r.action)?.let { stringResource(it.labelRes()) } ?: r.action
            val extras = buildList {
                if (r.voiceTraitsSent) add(context.getString(R.string.receipt_short_voice))
                if (r.protectedValues > 0) add(context.getString(R.string.receipt_short_protected, r.protectedValues))
                if (r.glossaryTerms > 0) add(context.getString(R.string.receipt_short_glossary, r.glossaryTerms))
                r.register?.let { add(it) }
                add(context.getString(if (r.succeeded) R.string.outcome_preview else R.string.outcome_error))
            }.joinToString(" · ")
            BodyText(stringResource(R.string.privacy_last_row, action, r.charactersSent, dateTime.format(Date(r.atMillis))) + "\n" + extras)
        }
        BodyText(stringResource(R.string.privacy_receipts_zero_trace), muted = true)

        SectionHeader(stringResource(R.string.privacy_never_title))
        BodyText(stringResource(R.string.privacy_never_body))
        PrivacyTable()

        NavRow(stringResource(R.string.privacy_audit), { showAudit = !showAudit }, stringResource(R.string.privacy_audit_body), Icons.Filled.ListAlt)
        if (showAudit) {
            current?.audit.orEmpty().take(30).forEach { event ->
                BodyText("${dateTime.format(Date(event.atMillis))} · ${auditLabel(event.type)}${event.detail?.let { " · $it" } ?: ""}", muted = true)
            }
            TextButton(onClick = { auditExporter.launch("intentkey-audit.csv") }) { Text(stringResource(R.string.privacy_audit_export)) }
        }
        NavRow(
            stringResource(R.string.privacy_snapshots, current?.snapshots?.size ?: 0),
            { scope.launch { graph.privateData.clearSnapshots() } },
            stringResource(R.string.privacy_snapshots_body),
            Icons.Filled.History,
        )
        NavRow(stringResource(R.string.privacy_export), { exporter.launch("intentkey-data.json") }, stringResource(R.string.privacy_export_body), Icons.Filled.Download)
        NavRow(stringResource(R.string.privacy_delete_local), { confirmLocal = true }, stringResource(R.string.privacy_delete_local_body), Icons.Filled.Delete)
        NavRow(stringResource(R.string.privacy_delete_server), { confirmServer = true }, stringResource(R.string.privacy_delete_server_body), Icons.Filled.DeleteForever)
        NavRow(stringResource(R.string.privacy_policy), { context.openUrl(BuildConfig.PRIVACY_POLICY_URL) }, icon = Icons.Filled.Description)
        NavRow(
            stringResource(R.string.help_privacy_contact, BuildConfig.SUPPORT_EMAIL),
            { context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${BuildConfig.SUPPORT_EMAIL}"))) },
            icon = Icons.Filled.Email,
        )
    }

    if (confirmLocal) {
        AlertDialog(
            onDismissRequest = { confirmLocal = false },
            title = { Text(stringResource(R.string.privacy_delete_local_confirm_title)) },
            text = { Text(stringResource(R.string.privacy_delete_local_confirm_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmLocal = false
                    scope.launch {
                        graph.privateData.deleteAll()
                        graph.images.deleteAll()
                        graph.usage.clear()
                        graph.assistant.deleteSaved(clearCurrent = true)
                        snackbar.showSnackbar(msgLocal)
                    }
                }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = { TextButton(onClick = { confirmLocal = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
    if (showShared) {
        val status = ai.intentkey.ui.KeyboardSetup.status(context)
        val report = graph.usage.previewReport(BuildConfig.VERSION_NAME, status.enabled, status.selected)
        val text = remember(report) {
            kotlinx.serialization.json.Json { prettyPrint = true }.encodeToString(ai.intentkey.core.metrics.DailyReport.serializer(), report)
        }
        AlertDialog(
            onDismissRequest = { showShared = false },
            title = { Text(stringResource(R.string.privacy_share_usage_preview)) },
            text = {
                androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                    Text(stringResource(R.string.privacy_share_usage_preview_body))
                    Text(text, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = { showShared = false }) { Text(stringResource(R.string.action_close)) } },
        )
    }
    if (confirmServer) {
        AlertDialog(
            onDismissRequest = { confirmServer = false },
            title = { Text(stringResource(R.string.privacy_delete_server_confirm_title)) },
            text = { Text(stringResource(R.string.privacy_delete_server_confirm_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmServer = false
                    scope.launch { snackbar.showSnackbar(if (graph.transforms.deleteServerData()) msgServer else msgServerFailed) }
                }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = { TextButton(onClick = { confirmServer = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
private fun auditLabel(type: AuditType): String = stringResource(
    when (type) {
        AuditType.CONSENT_GRANTED -> R.string.audit_consent_granted
        AuditType.CONSENT_REVOKED -> R.string.audit_consent_revoked
        AuditType.CLOUD_PAUSED -> R.string.audit_paused
        AuditType.CLOUD_RESUMED -> R.string.audit_resumed
        AuditType.ZERO_TRACE_ON -> R.string.audit_zero_trace_on
        AuditType.ZERO_TRACE_OFF -> R.string.audit_zero_trace_off
        AuditType.LOCAL_DATA_DELETED -> R.string.audit_local_deleted
        AuditType.SERVER_DATA_DELETED -> R.string.audit_server_deleted
        AuditType.DATA_EXPORTED -> R.string.audit_exported
        AuditType.ORG_JOINED -> R.string.audit_org_joined
        AuditType.ORG_LEFT -> R.string.audit_org_left
        AuditType.MICROPHONE_ALLOWED -> R.string.audit_microphone
        AuditType.VOICE_SAMPLES_DELETED -> R.string.audit_voice_deleted
        AuditType.SNAPSHOTS_CLEARED -> R.string.audit_snapshots_cleared
        AuditType.USAGE_SHARING_ON -> R.string.audit_usage_sharing_on
        AuditType.USAGE_SHARING_OFF -> R.string.audit_usage_sharing_off
        AuditType.CHAT_HISTORY_OFF -> R.string.audit_chat_history_off
    },
)

/** Whether Gemini Nano can run actions on this phone, with a one-time download when it can. */
@Composable
private fun GeminiNanoRow() {
    val graph = LocalContext.current.appGraph
    val status by graph.nano.status.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    SectionHeader(stringResource(R.string.nano_title))
    val language = graph.settings.current.activeLanguage
    BodyText(
        when (status) {
            GeminiNano.Status.CHECKING -> stringResource(R.string.nano_checking)
            GeminiNano.Status.UNSUPPORTED -> stringResource(R.string.nano_unsupported)
            GeminiNano.Status.DOWNLOADABLE -> stringResource(R.string.nano_downloadable)
            GeminiNano.Status.DOWNLOADING -> stringResource(R.string.nano_downloading)
            GeminiNano.Status.READY -> stringResource(
                R.string.nano_ready,
                graph.nano.readyActions(language).joinToString(", ") { context.getString(it.labelRes()) },
            )
        },
        muted = status != GeminiNano.Status.READY,
    )
    if (status == GeminiNano.Status.DOWNLOADABLE) {
        OutlinedButton(onClick = { scope.launch { graph.nano.download(graph.settings.current.enabledLanguages) } }) {
            Text(stringResource(R.string.nano_download))
        }
    }
}
