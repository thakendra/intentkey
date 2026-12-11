package ai.intentkey.ui

import ai.intentkey.BuildConfig
import ai.intentkey.R
import ai.intentkey.appGraph
import ai.intentkey.ui.help.HelpScreen
import ai.intentkey.ui.help.LicensesScreen
import ai.intentkey.ui.home.HomeScreen
import ai.intentkey.ui.languages.LanguagesScreen
import ai.intentkey.ui.onboarding.EnableKeyboardScreen
import ai.intentkey.ui.onboarding.HowItWorksScreen
import ai.intentkey.ui.onboarding.KeyboardTestScreen
import ai.intentkey.ui.onboarding.LanguagesSetupScreen
import ai.intentkey.ui.onboarding.PrivacyChoiceScreen
import ai.intentkey.ui.onboarding.VoiceBuilderScreen
import ai.intentkey.ui.onboarding.VoiceIntroScreen
import ai.intentkey.ui.onboarding.WelcomeScreen
import ai.intentkey.ui.privacy.PrivacyScreen
import ai.intentkey.ui.settings.AppStylesScreen
import ai.intentkey.ui.settings.DictionaryScreen
import ai.intentkey.ui.settings.GlossaryScreen
import ai.intentkey.ui.settings.OrganizationScreen
import ai.intentkey.ui.settings.PhrasesScreen
import ai.intentkey.ui.settings.SettingsScreen
import ai.intentkey.ui.subscription.SubscriptionScreen
import ai.intentkey.ui.theme.IntentKeyTheme
import ai.intentkey.ui.voice.ProfileEditorScreen
import ai.intentkey.ui.voice.VoiceScreen
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController

class MainActivity : ComponentActivity() {

    private var pendingDestination by mutableStateOf<String?>(null)
    /** An image shared to IntentKey ("Share → Ask IntentKey"). */
    private var sharedImage by mutableStateOf<android.net.Uri?>(null)

    private fun readIntent(intent: Intent) {
        pendingDestination = intent.getStringExtra(EXTRA_DESTINATION)
        if (intent.action == Intent.ACTION_SEND && intent.type?.startsWith("image/") == true) {
            @Suppress("DEPRECATION")
            val uri = if (android.os.Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, android.net.Uri::class.java)
            else intent.getParcelableExtra(Intent.EXTRA_STREAM) as? android.net.Uri
            if (uri != null) {
                sharedImage = uri
                pendingDestination = Routes.IMAGES
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        readIntent(intent)
        val graph = appGraph
        setContent {
            val settings by graph.settings.state.collectAsStateWithLifecycle()
            IntentKeyTheme(settings.theme) {
                Surface(Modifier.fillMaxSize()) {
                    AppNavigation(
                        onboardingComplete = settings.onboardingComplete,
                        pendingDestination = pendingDestination,
                        onDestinationHandled = { pendingDestination = null },
                        sharedImage = sharedImage,
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // Rotation restarts the activity; only a return from the background counts as an app open.
        if (!restartingForConfig) appGraph.usage.appOpened()
        restartingForConfig = false
    }

    override fun onStop() {
        restartingForConfig = isChangingConfigurations
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readIntent(intent)
    }

    companion object {
        private var restartingForConfig = false
        const val EXTRA_DESTINATION = "ai.intentkey.destination"
        const val DESTINATION_PRIVACY = Routes.PRIVACY
    }
}

object Routes {
    const val WELCOME = "welcome"
    const val HOW = "how"
    const val LANGUAGES_SETUP = "languages-setup"
    const val VOICE_INTRO = "voice-intro"
    const val VOICE_BUILDER = "voice-builder"
    const val PRIVACY_CHOICE = "privacy-choice"
    const val ENABLE = "enable"
    const val TEST = "test"
    const val HOME = "home"
    const val LANGUAGES = "languages"
    const val VOICE = "voice"
    const val PRIVACY = "privacy"
    const val SETTINGS = "settings"
    const val SUBSCRIPTION = "subscription"
    const val HELP = "help"
    const val DICTIONARY = "dictionary"
    const val LICENSES = "licenses"
    const val PROFILE = "profile/{id}"
    const val PHRASES = "phrases"
    const val APP_STYLES = "app-styles"
    const val GLOSSARY = "glossary"
    const val ORGANIZATION = "organization"
    const val THEMES = "themes"
    const val IMAGES = "images"
    const val STUDY = "study"
    const val CALENDAR = "calendar"
    const val ASSISTANT = "assistant"
    const val NOTES = "notes"
    const val TOOL_REPLY = "tool-reply"
    const val TOOL_WRITE = "tool-write"
    const val TOOL_WEB = "tool-web"
    const val THEME_AI = "theme-ai"
    const val USAGE = "usage"
    const val FEEDBACK = "feedback"
    /** Plus, optionally for a specific product (a price test's variant). */
    fun subscription(productId: String?) = if (productId == null) SUBSCRIPTION else "$SUBSCRIPTION?product=${android.net.Uri.encode(productId)}"
    /** The assistant, optionally starting with [prompt] (sent once, when online actions are allowed). */
    fun assistant(prompt: String?) = if (prompt == null) ASSISTANT else "$ASSISTANT?prompt=${android.net.Uri.encode(prompt)}"
    fun profile(id: String) = "profile/$id"
}

private data class Tab(val route: String, val label: Int, val icon: ImageVector)

private val tabs = listOf(
    Tab(Routes.HOME, R.string.nav_home, Icons.Filled.Home),
    Tab(Routes.CALENDAR, R.string.nav_calendar, Icons.Filled.CalendarMonth),
    Tab(Routes.ASSISTANT, R.string.nav_assistant, Icons.Filled.AutoAwesome),
    Tab(Routes.SETTINGS, R.string.nav_settings, Icons.Filled.Settings),
)

@Composable
private fun AppNavigation(onboardingComplete: Boolean, pendingDestination: String?, onDestinationHandled: () -> Unit, sharedImage: android.net.Uri?) {
    val nav = rememberNavController()
    val start = remember(onboardingComplete) { if (onboardingComplete) Routes.HOME else Routes.WELCOME }
    val backStack by nav.currentBackStackEntryAsState()
    // The assistant's route carries an optional prompt; tabs compare the route without it.
    val current = backStack?.destination?.route?.substringBefore('?')
    val usage = LocalContext.current.appGraph.usage
    // Setup progress, counted so drop-off per step shows (only the step name, never input).
    LaunchedEffect(current) { onboardingStep(current)?.let(usage::reached) }

    LaunchedEffect(pendingDestination) {
        if (pendingDestination != null) {
            nav.navigate(pendingDestination) { launchSingleTop = true }
            onDestinationHandled()
        }
    }

    val bottomBar: @Composable () -> Unit = {
        if (onboardingComplete && tabs.any { it.route == current }) {
            NavigationBar {
                tabs.forEach { tab ->
                    NavigationBarItem(
                        selected = current == tab.route,
                        onClick = { nav.switchTab(tab.route) },
                        icon = { Icon(tab.icon, contentDescription = null) },
                        label = { Text(stringResource(tab.label)) },
                    )
                }
            }
        }
    }

    val keyboard = ai.intentkey.ui.rememberKeyboardStatus()
    var offerSwitch by remember { mutableStateOf(false) }
    LaunchedEffect(onboardingComplete, current) {
        if (onboardingComplete && !switchOfferedThisLaunch && current != null && tabs.any { it.route == current } && !keyboard.selected) {
            switchOfferedThisLaunch = true
            offerSwitch = true
        }
    }
    if (offerSwitch) ai.intentkey.ui.KeyboardSwitchSheet(onDismiss = { offerSwitch = false })

    Box(Modifier.fillMaxSize()) {
        NavHost(navController = nav, startDestination = start) {
            composable(Routes.WELCOME) {
                WelcomeScreen(
                    onSetup = { nav.navigate(Routes.HOW) },
                    onExplore = { nav.finishOnboarding() },
                    onPrivacy = { nav.navigate(Routes.PRIVACY) },
                    onLanguages = { nav.navigate(Routes.HELP) },
                )
            }
            composable(Routes.HOW) { HowItWorksScreen(onBack = nav::popBackStack, onContinue = { nav.navigate(Routes.LANGUAGES_SETUP) }) }
            composable(Routes.LANGUAGES_SETUP) {
                LanguagesSetupScreen(onBack = nav::popBackStack, onContinue = { nav.navigate(Routes.VOICE_INTRO) })
            }
            composable(Routes.VOICE_INTRO) {
                VoiceIntroScreen(
                    onBack = nav::popBackStack,
                    onSetup = { nav.navigate(Routes.VOICE_BUILDER) },
                    onLater = { nav.navigate(Routes.PRIVACY_CHOICE) },
                )
            }
            composable(Routes.VOICE_BUILDER) {
                VoiceBuilderScreen(onBack = nav::popBackStack, onDone = { nav.navigate(Routes.PRIVACY_CHOICE) })
            }
            composable(Routes.PRIVACY_CHOICE) {
                PrivacyChoiceScreen(onBack = nav::popBackStack, onContinue = { nav.navigate(Routes.ENABLE) })
            }
            composable(Routes.ENABLE) {
                EnableKeyboardScreen(onBack = nav::popBackStack, onContinue = { nav.navigate(Routes.TEST) })
            }
            composable(Routes.TEST) {
                KeyboardTestScreen(onBack = nav::popBackStack, onFinish = { nav.finishOnboarding() })
            }
            composable(Routes.HOME) {
                HomeScreen(
                    bottomBar = bottomBar,
                    onFinishSetup = { nav.navigate(Routes.ENABLE) },
                    onTryKeyboard = { nav.navigate(Routes.TEST) },
                    onOpen = { route -> if (route.substringBefore('?') == Routes.ASSISTANT) nav.switchTab(route) else nav.navigate(route) },
                    onOpenSubscription = { nav.navigate(Routes.SUBSCRIPTION) },
                )
            }
            composable(Routes.CALENDAR) { ai.intentkey.ui.copilot.CalendarScreen(bottomBar = bottomBar, onOpenAssistant = { nav.switchTab(Routes.ASSISTANT) }) }
            composable(
                "${Routes.ASSISTANT}?prompt={prompt}",
                arguments = listOf(androidx.navigation.navArgument("prompt") { nullable = true; defaultValue = null }),
            ) { entry -> ai.intentkey.ui.copilot.AssistantScreen(bottomBar = bottomBar, initialPrompt = entry.arguments?.getString("prompt")) }
            composable(Routes.NOTES) { ai.intentkey.ui.copilot.NotesScreen(onBack = { nav.popBackStack() }, onOpenAssistant = { nav.switchTab(Routes.ASSISTANT) }) }
            composable(Routes.USAGE) {
                ai.intentkey.ui.usage.UsageScreen(
                    onBack = { nav.popBackStack() },
                    onOpenSubscription = { nav.navigate(Routes.SUBSCRIPTION) },
                    onOpenPrivacy = { nav.navigate(Routes.PRIVACY) },
                )
            }
            composable(Routes.FEEDBACK) { ai.intentkey.ui.feedback.FeedbackScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.TOOL_REPLY) { ai.intentkey.ui.copilot.ReplyGuideScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.TOOL_WRITE) { ai.intentkey.ui.copilot.WriteToolScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.TOOL_WEB) { ai.intentkey.ui.copilot.WebAnswerScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.THEME_AI) { ai.intentkey.ui.copilot.ThemeCreatorScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.LANGUAGES) { LanguagesScreen(bottomBar = {}, onBack = { nav.popBackStack() }) }
            composable(Routes.VOICE) {
                VoiceScreen(
                    bottomBar = {},
                    onOpenDictionary = { nav.navigate(Routes.DICTIONARY) },
                    onOpenProfile = { nav.navigate(Routes.profile(it)) },
                    onOpenGlossary = { nav.navigate(Routes.GLOSSARY) },
                    onBack = { nav.popBackStack() },
                )
            }
            composable(Routes.PROFILE) { entry ->
                ProfileEditorScreen(profileId = entry.arguments?.getString("id").orEmpty(), onBack = { nav.popBackStack() })
            }
            composable(Routes.PHRASES) { PhrasesScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.APP_STYLES) { AppStylesScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.GLOSSARY) { GlossaryScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.ORGANIZATION) { OrganizationScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.IMAGES) { ai.intentkey.ui.images.ImageStudioScreen(onBack = { nav.popBackStack() }, sharedImage = sharedImage) }
            composable(Routes.STUDY) { ai.intentkey.ui.study.StudyScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.THEMES) { ai.intentkey.ui.themes.ThemeStudioScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.PRIVACY) {
                PrivacyScreen(bottomBar = {}, onBack = { nav.popBackStack() })
            }
            composable(Routes.SETTINGS) {
                SettingsScreen(
                    bottomBar = bottomBar,
                    onOpenSubscription = { nav.navigate(Routes.SUBSCRIPTION) },
                    onOpenHelp = { nav.navigate(Routes.HELP) },
                    onOpenDictionary = { nav.navigate(Routes.DICTIONARY) },
                    onOpenLicenses = { nav.navigate(Routes.LICENSES) },
                    onOpenPhrases = { nav.navigate(Routes.PHRASES) },
                    onOpenStyles = { nav.navigate(Routes.APP_STYLES) },
                    onOpenGlossary = { nav.navigate(Routes.GLOSSARY) },
                    onOpenOrganization = { nav.navigate(Routes.ORGANIZATION) },
                    onOpenThemes = { nav.navigate(Routes.THEMES) },
                    onOpenImages = { nav.navigate(Routes.IMAGES) },
                    onOpenStudy = { nav.navigate(Routes.STUDY) },
                    onOpenLanguages = { nav.navigate(Routes.LANGUAGES) },
                    onOpenVoice = { nav.navigate(Routes.VOICE) },
                    onOpenPrivacy = { nav.navigate(Routes.PRIVACY) },
                    onOpenNotes = { nav.navigate(Routes.NOTES) },
                    onOpenUsage = { nav.navigate(Routes.USAGE) },
                    onOpenFeedback = { nav.navigate(Routes.FEEDBACK) },
                )
            }
            composable(
                "${Routes.SUBSCRIPTION}?product={product}",
                arguments = listOf(androidx.navigation.navArgument("product") { nullable = true; defaultValue = null }),
            ) { entry -> SubscriptionScreen(onBack = nav::popBackStack, enabled = BuildConfig.ENABLE_SUBSCRIPTIONS, productId = entry.arguments?.getString("product")) }
            composable(Routes.HELP) { HelpScreen(onBack = nav::popBackStack) }
            composable(Routes.DICTIONARY) { DictionaryScreen(onBack = nav::popBackStack) }
            composable(Routes.LICENSES) { LicensesScreen(onBack = nav::popBackStack) }
        }
    }
}

private fun NavHostController.switchTab(route: String) {
    navigate(route) {
        popUpTo(Routes.HOME) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/** The keyboard-switch sheet is offered at most once per app launch. */
private var switchOfferedThisLaunch = false

/** The setup step a route belongs to, for the onboarding funnel. */
private fun onboardingStep(route: String?): String? = when (route) {
    Routes.WELCOME -> "welcome"
    Routes.HOW -> "how"
    Routes.LANGUAGES_SETUP -> "languages"
    Routes.VOICE_INTRO, Routes.VOICE_BUILDER -> "voice"
    Routes.PRIVACY_CHOICE -> "privacy"
    Routes.ENABLE -> "enable"
    Routes.TEST -> "test"
    else -> null
}

private fun NavHostController.finishOnboarding() {
    val graph = context.appGraph
    graph.usage.reached("done")
    graph.settings.launchUpdate { it.copy(onboardingComplete = true) }
    navigate(Routes.HOME) {
        popUpTo(Routes.WELCOME) { inclusive = true }
        launchSingleTop = true
    }
}
