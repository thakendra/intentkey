package ai.intentkey.ui

import ai.intentkey.appGraph
import ai.intentkey.data.AuditType
import android.Manifest
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.launch

/**
 * A keyboard cannot show a permission prompt itself, so the first tap on Dictate opens this
 * transparent screen just long enough to ask for the microphone, then returns to the app the user
 * was typing in.
 */
class PermissionActivity : ComponentActivity() {
    private val request = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) appGraph.scope.launch { appGraph.privateData.recordAudit(AuditType.MICROPHONE_ALLOWED) }
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) request.launch(Manifest.permission.RECORD_AUDIO)
    }
}
