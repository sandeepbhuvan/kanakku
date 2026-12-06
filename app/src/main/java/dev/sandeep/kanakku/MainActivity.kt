package dev.sandeep.kanakku

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.DonutLarge
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import dev.sandeep.kanakku.data.AppSettings
import dev.sandeep.kanakku.ui.AccountsScreen
import dev.sandeep.kanakku.ui.ApiKeyScreen
import dev.sandeep.kanakku.ui.BudgetsScreen
import dev.sandeep.kanakku.ui.CategoriesScreen
import dev.sandeep.kanakku.ui.EditScreen
import dev.sandeep.kanakku.ui.ExpensesScreen
import dev.sandeep.kanakku.ui.HomeScreen
import dev.sandeep.kanakku.ui.KCard
import dev.sandeep.kanakku.ui.RecurringScreen
import dev.sandeep.kanakku.ui.SettingsScreen
import dev.sandeep.kanakku.ui.SmsImportScreen
import dev.sandeep.kanakku.ui.theme.K
import dev.sandeep.kanakku.ui.theme.KanakkuTheme
import dev.sandeep.kanakku.voice.VoiceCaptureActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.time.YearMonth

class MainActivity : ComponentActivity() {
    private val incoming = MutableStateFlow<Intent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // "Say an expense" from the app icon: open the voice sheet on its own, without the app behind it.
        if (savedInstanceState == null && intent?.action == ACTION_SAY) {
            startActivity(Intent(this, VoiceCaptureActivity::class.java))
            if (isTaskRoot) { finish(); return }
        }
        enableEdgeToEdge()
        incoming.value = intent
        app.scope.launch { app.catchUp() }
        setContent {
            val settings by app.settings.flow.collectAsState(null)
            val s = settings ?: return@setContent
            KanakkuTheme(s.theme) {
                if (!s.onboardingDone) Onboarding() else AppRoot(s, incoming)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == ACTION_SAY) { startActivity(Intent(this, VoiceCaptureActivity::class.java)); return }
        incoming.value = intent
    }

    companion object {
        const val EXTRA_EXPENSE_ID = "expense_id"
        const val EXTRA_ADD = "add"
        /** Which tab to open: "split" or "more". */
        const val EXTRA_ROUTE = "route"
        const val ACTION_SAY = "dev.sandeep.kanakku.action.SAY"
        const val ACTION_TYPE = "dev.sandeep.kanakku.action.TYPE"
        const val ACTION_SPLIT = "dev.sandeep.kanakku.action.SPLIT"
    }
}

private enum class Tab(val route: String, val label: String, val icon: ImageVector) {
    HOME("home", "Home", Icons.Rounded.DonutLarge),
    EXPENSES("expenses", "Expenses", Icons.AutoMirrored.Rounded.ReceiptLong),
    SPLIT("split", "Split", Icons.AutoMirrored.Rounded.CallSplit),
    MORE("more", "More", Icons.Rounded.MoreHoriz),
}

@Composable
private fun AppRoot(settings: AppSettings, incoming: MutableStateFlow<Intent?>) {
    val ctx = LocalContext.current
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    var month by rememberSaveable { mutableStateOf(YearMonth.now()) }
    var categoryFilter by rememberSaveable { mutableStateOf<Long?>(null) }
    var sharedText by remember { mutableStateOf<String?>(null) }
    var newRule by remember { mutableIntStateOf(0) }
    val snackbar = remember { SnackbarHostState() }
    val pending by incoming.collectAsState()
    // Lives as long as the app is open: swiping between tabs keeps a split in progress; nothing is stored.
    val split: dev.sandeep.kanakku.split.SplitViewModel = androidx.lifecycle.viewmodel.compose.viewModel()

    // The tabs live in one swipeable pager; other screens stack on top through the NavHost.
    val pager = rememberPagerState { Tab.entries.size }

    LaunchedEffect(pending) {
        val i = pending ?: return@LaunchedEffect
        incoming.value = null
        when {
            i.action == Intent.ACTION_SEND && i.type?.startsWith("text/") == true -> {
                sharedText = i.getStringExtra(Intent.EXTRA_TEXT)
                nav.navigate("sms")
            }
            i.getBooleanExtra(MainActivity.EXTRA_ADD, false) || i.action == MainActivity.ACTION_TYPE -> nav.navigate("edit/0")
            i.action == MainActivity.ACTION_SPLIT -> { nav.popBackStack("tabs", false); pager.scrollToPage(Tab.SPLIT.ordinal) }
            i.getStringExtra(MainActivity.EXTRA_ROUTE) != null -> nav.navigate(i.getStringExtra(MainActivity.EXTRA_ROUTE)!!)
            i.getLongExtra(MainActivity.EXTRA_EXPENSE_ID, 0L) != 0L -> nav.navigate("edit/${i.getLongExtra(MainActivity.EXTRA_EXPENSE_ID, 0L)}")
        }
    }

    val scope = rememberCoroutineScope()
    fun goTo(t: Tab) = scope.launch { pager.animateScrollToPage(t.ordinal) }
    // Deletes right away with an Undo bar. Runs in this scope so leaving the screen doesn't cancel the Undo.
    // Clip and photo files are kept; the daily clean-up removes the ones no entry uses.
    val deleteWithUndo: (dev.sandeep.kanakku.data.Expense) -> Unit = { e ->
        scope.launch {
            ctx.app.db.expenses().delete(e)
            dev.sandeep.kanakku.widget.Widgets.refresh(ctx)
            snackbar.currentSnackbarData?.dismiss()
            val r = snackbar.showSnackbar(
                "Deleted ${e.payee.ifBlank { "entry" }} · ${dev.sandeep.kanakku.util.Money.format(e.amountPaise)}", "Undo",
                duration = androidx.compose.material3.SnackbarDuration.Long,
            )
            if (r == androidx.compose.material3.SnackbarResult.ActionPerformed) {
                ctx.app.db.expenses().insert(e)
                dev.sandeep.kanakku.widget.Widgets.refresh(ctx)
            }
        }
    }
    val onTabs = route == "tabs"
    val tab = if (onTabs) Tab.entries[pager.currentPage] else null
    androidx.activity.compose.BackHandler(enabled = onTabs && pager.currentPage != 0) { goTo(Tab.HOME) }

    Scaffold(
        containerColor = K.background,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (tab != null) {
                fun item(t: Tab) = dev.sandeep.kanakku.ui.NavItem(t.label, t.icon, t == tab) { goTo(t) }
                dev.sandeep.kanakku.ui.MicBottomBar(
                    left = listOf(item(Tab.HOME), item(Tab.EXPENSES)),
                    right = listOf(item(Tab.SPLIT), item(Tab.MORE)),
                    onMic = { ctx.startActivity(Intent(ctx, VoiceCaptureActivity::class.java)) },
                    onType = { nav.navigate("edit/0") },
                )
            }
        },
    ) { pad ->
        NavHost(nav, startDestination = "tabs", modifier = Modifier.background(K.background)) {
            composable("tabs") {
                HorizontalPager(pager, beyondViewportPageCount = 1, key = { Tab.entries[it].route }) { page ->
                    when (Tab.entries[page]) {
                        Tab.HOME -> HomeScreen(month, { month = it }, settings, pad,
                            onCategory = { categoryFilter = it; goTo(Tab.EXPENSES) }, onAllExpenses = { categoryFilter = null; goTo(Tab.EXPENSES) },
                            onEdit = { nav.navigate("edit/$it") }, onOpen = { nav.navigate(it) })
                        Tab.EXPENSES -> ExpensesScreen(month, { month = it }, categoryFilter, { categoryFilter = it }, pad, deleteWithUndo,
                            onAdd = { nav.navigate("edit/0") }) { nav.navigate("edit/$it") }
                        Tab.SPLIT -> dev.sandeep.kanakku.split.SplitScreen(split, pad) { nav.navigate(it) }
                        Tab.MORE -> SettingsScreen(settings, pad) { nav.navigate(it) }
                    }
                }
            }
            composable("recurring") {
                Scaffold(
                    containerColor = K.background,
                    topBar = { dev.sandeep.kanakku.ui.KTopBar("Recurring", onBack = { nav.popBackStack() }) },
                    floatingActionButton = {
                        FloatingActionButton(onClick = { newRule++ }, containerColor = K.mintStrong, contentColor = K.onMintStrong) {
                            Icon(Icons.Rounded.Add, "Add a recurring entry")
                        }
                    },
                ) { p -> RecurringScreen(p, newRule) }
            }
            composable("breakdown") {
                dev.sandeep.kanakku.ui.BreakdownScreen(month, { month = it }, onBack = { nav.popBackStack() }) { id ->
                    categoryFilter = id; nav.popBackStack(); goTo(Tab.EXPENSES)
                }
            }
            composable("languages") { dev.sandeep.kanakku.ui.LanguagesScreen(settings.languages) { nav.popBackStack() } }
            composable("edit/{id}") { e -> EditScreen(e.arguments?.getString("id")?.toLongOrNull() ?: 0L, deleteWithUndo) { nav.popBackStack() } }
            composable("apikey") { ApiKeyScreen({ nav.popBackStack() }) }
            composable("accounts") { dev.sandeep.kanakku.ui.AccountsScreen(onBack = { nav.popBackStack() }, onOpen = { nav.navigate(it) }) }
            composable("card/{id}") { e ->
                dev.sandeep.kanakku.ui.CardScreen(e.arguments?.getString("id")?.toLongOrNull() ?: 0L, onBack = { nav.popBackStack() }, onOpen = { nav.navigate(it) })
            }
            composable("categories") { CategoriesScreen { nav.popBackStack() } }
            composable("payees") { dev.sandeep.kanakku.ui.PayeesScreen { nav.popBackStack() } }
            composable("budgets") { BudgetsScreen { nav.popBackStack() } }
            composable("people") { dev.sandeep.kanakku.split.PeopleScreen { nav.popBackStack() } }
            composable("splits") { dev.sandeep.kanakku.split.SplitHistoryScreen { nav.popBackStack() } }
            composable("quickadd") { dev.sandeep.kanakku.ui.QuickAddScreen { nav.popBackStack() } }
            composable("backups") { dev.sandeep.kanakku.backup.BackupScreen { nav.popBackStack() } }
            composable("import") { dev.sandeep.kanakku.importer.ImportScreen { nav.popBackStack() } }
            composable("sms") { SmsImportScreen(sharedText) { sharedText = null; nav.popBackStack() } }
        }
    }
}


@Composable
private fun Onboarding() {
    val ctx = LocalContext.current
    val app = ctx.app
    val scope = rememberCoroutineScope()
    var step by rememberSaveable { mutableIntStateOf(0) }
    val perms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { step = 3 }

    val settings by app.settings.flow.collectAsState(null)
    when (step) {
        1 -> dev.sandeep.kanakku.ui.LanguagesScreen(settings?.languages ?: dev.sandeep.kanakku.util.Languages.DEFAULT, onboarding = true) { step = 4 }
        4 -> ApiKeyScreen(onBack = { step = 2 }, onboarding = true)
        else -> Box(Modifier.fillMaxSize().background(K.background).padding(24.dp), contentAlignment = Alignment.Center) {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                when (step) {
                    0 -> {
                        Text("Kanakku", style = MaterialTheme.typography.displayMedium, color = K.mintStrong)
                        Text("Say what you spent. It lands on the right day.", style = MaterialTheme.typography.titleLarge)
                        KCard(color = K.mint) {
                            Text("Tap the mic and say something like “lunch at Paragon 450 yesterday 2pm” or “auto 80 kal shaam ko”, in English, your own language or a mix. Add the home-screen widget to record in one tap.",
                                style = MaterialTheme.typography.bodyLarge)
                        }
                        Button(onClick = { step = 1 }, modifier = Modifier.fillMaxWidth()) { Text("Get started") }
                    }
                    2 -> {
                        Text("Two permissions", style = MaterialTheme.typography.headlineSmall)
                        KCard {
                            Text("Microphone", style = MaterialTheme.typography.titleSmall)
                            Text("Only while you're recording an expense.", style = MaterialTheme.typography.bodyMedium, color = K.inkMuted)
                        }
                        KCard {
                            Text("Notifications", style = MaterialTheme.typography.titleSmall)
                            Text("When a recurring expense is added or Gemini corrects an offline save.", style = MaterialTheme.typography.bodyMedium, color = K.inkMuted)
                        }
                        Button(modifier = Modifier.fillMaxWidth(), onClick = {
                            val list = buildList {
                                add(Manifest.permission.RECORD_AUDIO)
                                if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
                            }
                            perms.launch(list.toTypedArray())
                        }) { Text("Allow") }
                        TextButton(onClick = { step = 3 }, modifier = Modifier.fillMaxWidth()) { Text("Later") }
                    }
                    else -> {
                        Text("You're set", style = MaterialTheme.typography.headlineSmall)
                        Text("Next: add your bank accounts in Settings. You can import this month's bank SMS from Settings › Import and backup.",
                            style = MaterialTheme.typography.bodyLarge)
                        Button(modifier = Modifier.fillMaxWidth(), onClick = { scope.launch { app.settings.setOnboardingDone() } }) { Text("Open Kanakku") }
                    }
                }
            }
        }
    }
}
