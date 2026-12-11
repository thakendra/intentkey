package ai.intentkey

import ai.intentkey.billing.BillingRepository
import ai.intentkey.data.DictionaryRepository
import ai.intentkey.data.ManagedConfig
import ai.intentkey.data.PackRepository
import ai.intentkey.data.PrivateDataRepository
import ai.intentkey.data.SettingsRepository
import ai.intentkey.data.privateDataStore
import ai.intentkey.data.settingsDataStore
import ai.intentkey.net.IntentKeyApi
import ai.intentkey.net.TransformRepository
import ai.intentkey.ondevice.GeminiNano
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

class IntentKeyApp : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        graph.start()
    }
}

val Context.appGraph: AppGraph get() = (applicationContext as IntentKeyApp).graph

/**
 * Process-wide singletons. The keyboard service and the companion app run in the same process and
 * must share one instance of each DataStore.
 */
class AppGraph(private val app: Application) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
    }

    private val packsDir = File(app.filesDir, "packs")

    val settings = SettingsRepository(app.settingsDataStore, scope)
    val privateData = PrivateDataRepository(app.privateDataStore, scope, json)
    val dictionaries = DictionaryRepository(app.assets, packsDir, scope)

    private val _managed = MutableStateFlow(ManagedConfig.read(app))
    /** Device-management restrictions, refreshed when the EMM changes them. */
    val managed: StateFlow<ManagedConfig> = _managed

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        // Drop idle connections before the server does (65 s), so requests never land on a closed
        // keep-alive connection; retries stay off so an action is never sent twice.
        .connectionPool(okhttp3.ConnectionPool(5, 30, TimeUnit.SECONDS))
        .build()

    val api = IntentKeyApi(BuildConfig.API_BASE_URL, http, json)
    /** How often things happen on this phone (never what); powers "Your AI usage" and opt-in reports. */
    val usage = ai.intentkey.data.UsageStats(app, json)
    val transforms = TransformRepository(api, privateData, ::isOnline, managed = { _managed.value }, onAiResult = usage::aiResult)
    val usageReporter = ai.intentkey.data.UsageReporter(app, usage, privateData, transforms, { _managed.value }, scope)
    val packs = PackRepository(api, privateData, dictionaries, packsDir)
    val billing: BillingRepository by lazy { BillingRepository(app, transforms, scope) }
    /** Planner tasks and their reminders (Daily Life Copilot). */
    val taskService = ai.intentkey.planner.TaskService(app, privateData)
    /** The assistant conversation; saved conversations stay on this phone. */
    val assistant by lazy { ai.intentkey.ui.copilot.AssistantSession(this, File(app.filesDir, "assistant/chats.json")) }
    /** Image Studio results, on this phone only. */
    val images = ai.intentkey.data.ImageRepository(File(app.filesDir, "images"))
    /** Gemini Nano on supported phones: free, on-device actions. */
    val nano = GeminiNano(app)
    /** Theme Studio: community catalog, installed themes, favorites and the applied theme. */
    val themes = ai.intentkey.data.ThemeManager(
        remote = ai.intentkey.data.RemoteThemeSource(api, transforms),
        sample = ai.intentkey.data.SampleThemeSource({ app.assets.open("themes/sample-catalog.json").bufferedReader().use { it.readText() } }, json),
        library = ai.intentkey.data.ThemeLibrary(File(app.filesDir, "themes"), json),
        prefs = ai.intentkey.data.SettingsThemePrefs(settings),
    )

    fun start() {
        usage.installCrashHandler()
        ContextCompat.registerReceiver(
            app,
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    _managed.value = ManagedConfig.read(app)
                    applyManagedJoin()
                }
            },
            IntentFilter(Intent.ACTION_APPLICATION_RESTRICTIONS_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        applyManagedJoin()
        scope.launch { transforms.refreshOrg() }
        scope.launch {
            val loaded = settings.state.first()
            // Installs that finished setup before progress was counted.
            if (loaded.onboardingComplete) usage.reached("done")
            themes.load()
        }
        // Send pending usage counts at start and as soon as sharing is turned on.
        scope.launch {
            privateData.state.map { it.shareUsage }.distinctUntilChanged().collect { on ->
                if (on) usageReporter.send(force = true)
            }
        }
        scope.launch { images.load() }
        // Re-check on-device support whenever the user's languages change.
        scope.launch {
            settings.state.map { it.enabledLanguages }.distinctUntilChanged().collect { nano.refresh(it) }
        }
    }

    /** Managed deployment: join the organization named by the EMM join code, once. */
    private fun applyManagedJoin() {
        val code = _managed.value.joinCode ?: return
        scope.launch {
            val data = privateData.state.first()
            if (data.org == null) transforms.joinOrg(code)
        }
    }

    private fun isOnline(): Boolean {
        val manager = app.getSystemService(ConnectivityManager::class.java) ?: return true
        val capabilities = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
}
