package hu.rmz.hometodo

import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import hu.rmz.hometodo.data.SyncService
import hu.rmz.hometodo.model.Hu
import hu.rmz.hometodo.model.conflicts
import hu.rmz.hometodo.ui.AppBar
import hu.rmz.hometodo.ui.ConflictBanner
import hu.rmz.hometodo.ui.ConflictsScreen
import hu.rmz.hometodo.ui.StatsScreen
import hu.rmz.hometodo.ui.AppIcons
import hu.rmz.hometodo.ui.AppState
import hu.rmz.hometodo.ui.CalendarDialog
import hu.rmz.hometodo.ui.HomeTheme
import hu.rmz.hometodo.ui.HomeSection
import hu.rmz.hometodo.ui.HomeTabScreen
import hu.rmz.hometodo.ui.RecipeEditor
import hu.rmz.hometodo.ui.RecipeScreen
import hu.rmz.hometodo.ui.InvEditor
import hu.rmz.hometodo.ui.OccSheet
import hu.rmz.hometodo.ui.Overlay
import hu.rmz.hometodo.ui.PairHostScreen
import hu.rmz.hometodo.ui.PairJoinScreen
import hu.rmz.hometodo.ui.SettingsScreen
import hu.rmz.hometodo.ui.SetupScreen
import hu.rmz.hometodo.ui.ShoppingScreen
import hu.rmz.hometodo.ui.Tab
import hu.rmz.hometodo.ui.TaskEditor
import hu.rmz.hometodo.ui.TasksScreen
import hu.rmz.hometodo.ui.TodayScreen
import hu.rmz.hometodo.ui.WeekScreen
import hu.rmz.hometodo.ui.defaultCategory
import hu.rmz.hometodo.ui.toast
import java.io.File
import java.time.LocalDate

class MainActivity : ComponentActivity() {
    private val container get() = (application as HomeApp).container
    private lateinit var app: AppState

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        app = AppState(container, onServiceSettingsChanged = { SyncService.apply(this); askPermissions() })
        setContent {
            HomeTheme {
                Surface { AppRoot(app) }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        app.refreshToday()
        container.sync.start("ui")
        container.sync.syncNow()
        SyncService.apply(this)
        if (container.config.household() != null) askPermissions()
    }

    override fun onStop() {
        container.sync.stop("ui")
        super.onStop()
    }

    private var asked = false

    /** Értesítés (háttérszinkron jelzése) és – Android 17-től – helyi hálózat engedély. */
    private fun askPermissions() {
        if (asked) return
        asked = true
        val wanted = buildList {
            if (Build.VERSION.SDK_INT >= 33) add(android.Manifest.permission.POST_NOTIFICATIONS)
            val local = "android.permission.ACCESS_LOCAL_NETWORK"
            if (runCatching { packageManager.getPermissionInfo(local, 0) }.isSuccess) add(local)
        }.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (wanted.isNotEmpty()) permissionLauncher.launch(wanted.toTypedArray())
    }

    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        container.sync.householdChanged()
        container.sync.syncNow()
    }
}

@Composable
fun AppRoot(app: AppState) {
    val ctx = LocalContext.current
    val data by app.store.data.collectAsState()
    val cfg by app.config.value.collectAsState()
    val status by app.sync.status.collectAsState()

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val msg = runCatching {
                val bytes = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
                if (app.c.engine.importFile(bytes)) "Importálva, az adatok összefésülve." else "Nem volt új adat a fájlban."
            }.getOrElse { it.message ?: "Sikertelen import" }
            toast(ctx, msg)
        }
    }
    // Olvasható biztonsági mentés (R23).
    val backupSaveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            val msg = runCatching {
                ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(app.backupJson().toByteArray()) }
                "Mentés elkészült."
            }.getOrElse { it.message ?: "Sikertelen mentés" }
            toast(ctx, msg)
        }
    }
    fun readText(uri: android.net.Uri) = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
    val backupOpenLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) toast(ctx, runCatching { app.importBackup(readText(uri)) }.getOrElse { it.message ?: "Sikertelen betöltés" })
    }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) toast(ctx, runCatching { app.restoreHousehold(readText(uri)) }.getOrElse { it.message ?: "Sikertelen visszaállítás" })
    }
    val shopImportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) toast(ctx, runCatching { app.importShopping(readText(uri)) }.getOrElse { it.message ?: "Sikertelen betöltés" })
    }
    val backupName = { "otthoni-teendok-mentes-${LocalDate.now()}.json" }

    val onExport = {
        runCatching {
            val dir = File(ctx.cacheDir, "exports").apply { mkdirs() }
            val f = File(dir, "otthoni-teendok-${LocalDate.now()}.rmzhome")
            f.writeBytes(app.c.engine.exportFile())
            val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f)
            val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                type = "application/octet-stream"
                putExtra(android.content.Intent.EXTRA_STREAM, uri)
                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ctx.startActivity(android.content.Intent.createChooser(send, "Titkosított export küldése"))
        }.onFailure { toast(ctx, it.message ?: "Sikertelen export") }
        Unit
    }

    // A határidőig el nem végzett egyszeri teendők átkerülnek mára (R29), szinkron után is.
    LaunchedEffect(data, app.today) { app.carryOver() }

    BackHandler(enabled = app.overlays.isNotEmpty() || app.tab != Tab.TODAY || app.searching) {
        when {
            app.back() -> {}
            app.searching -> app.closeSearch()
            else -> app.tab = Tab.TODAY
        }
    }

    val overlay = app.overlays.lastOrNull()
    if (cfg.householdId == null && overlay == null) {
        SetupScreen(app, onRestore = { restoreLauncher.launch(arrayOf("application/json", "text/*", "application/octet-stream")) })
        return
    }
    when (overlay) {
        is Overlay.EditTask -> key(overlay) { TaskEditor(app, data, overlay) }
        is Overlay.ViewRecipe -> key(overlay) { RecipeScreen(app, data, overlay) }
        is Overlay.EditRecipe -> key(overlay) { RecipeEditor(app, data, overlay) }
        is Overlay.EditInv -> key(overlay) { InvEditor(app, data, overlay) }
        Overlay.Settings -> SettingsScreen(
            app, data, onExport, onImport = { importLauncher.launch(arrayOf("*/*")) },
            onBackup = { backupSaveLauncher.launch(backupName()) },
            onRestore = { backupOpenLauncher.launch(arrayOf("application/json", "text/*", "application/octet-stream")) },
            onShopImport = { shopImportLauncher.launch(arrayOf("*/*")) },
        )
        Overlay.Conflicts -> ConflictsScreen(app, data)
        Overlay.PairHost -> PairHostScreen(app)
        Overlay.PairJoin -> PairJoinScreen(app, data)
        null -> MainScaffold(app, data, syncing = status.busy)
    }
    if (overlay == null) {
        OccSheet(app, data)
        CalendarDialog(app)
    }
}

/** Keresőmező a felső sáv alatt (R30): az aktuális fül listáját szűri. */
@Composable
private fun SearchBar(app: AppState) {
    val focus = remember { FocusRequester() }
    OutlinedTextField(
        value = app.query,
        onValueChange = { app.query = it },
        placeholder = { Text("Keresés…") },
        singleLine = true,
        leadingIcon = { Icon(AppIcons.Search, null) },
        trailingIcon = { IconButton(onClick = { app.closeSearch() }) { Icon(AppIcons.Close, "Keresés bezárása") } },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).focusRequester(focus).testTag("searchField"),
    )
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

@Composable
private fun MainScaffold(app: AppState, data: hu.rmz.hometodo.model.HomeData, syncing: Boolean) {
    val title = when (app.tab) {
        Tab.TODAY -> "Ma"
        Tab.WEEK -> "Heti terv"
        Tab.SHOPPING -> "Bevásárlólista"
        Tab.TASKS -> "Minden feladat"
        Tab.HOME -> app.homeSection.label
        Tab.STATS -> "Kimutatás"
    }
    val conflicts = data.conflicts().size
    val day = app.viewDay
    val title2 = if (app.tab == Tab.TODAY && day != app.today) Hu.relDay(day, app.today) else title
    val subtitle = if (app.tab == Tab.TODAY) Hu.long(day).replaceFirstChar { it.uppercase() } else null
    val searchable = app.tab != Tab.STATS && !(app.tab == Tab.HOME && app.homeSection == HomeSection.MENU)
    val compactable = app.tab == Tab.TODAY || app.tab == Tab.WEEK || app.tab == Tab.TASKS
    Scaffold(
        topBar = {
            Column {
            AppBar(title2, subtitle) {
                if (searchable) IconButton(onClick = { if (app.searching) app.closeSearch() else app.searching = true }, modifier = Modifier.testTag("search")) {
                    Icon(AppIcons.Search, "Keresés")
                }
                if (compactable) IconButton(onClick = { app.updateCompact(!app.compact) }, modifier = Modifier.testTag("compact")) {
                    Icon(if (app.compact) AppIcons.Expand else AppIcons.Compact, if (app.compact) "Részletek mutatása" else "Tömör nézet")
                }
                // A kimutatás a felső sávból nyílik (R20); az alsó sávban az Otthon fül van a helyén.
                IconButton(onClick = { app.tab = if (app.tab == Tab.STATS) Tab.TODAY else Tab.STATS }, modifier = Modifier.testTag("stats")) {
                    Icon(AppIcons.Stats, "Kimutatás")
                }
                IconButton(onClick = { app.sync.syncNow() }) {
                    Box(contentAlignment = Alignment.Center) {
                        if (syncing) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                        else Icon(AppIcons.Sync, "Szinkronizálás")
                    }
                }
                IconButton(onClick = { app.open(Overlay.Settings) }, modifier = Modifier.testTag("settings")) { Icon(AppIcons.Settings, "Beállítások") }
            }
            if (searchable && app.searching) SearchBar(app)
            if (conflicts > 0) ConflictBanner(conflicts) { app.open(Overlay.Conflicts) }
            }
        },
        bottomBar = {
            NavigationBar {
                val icons = mapOf(Tab.TODAY to AppIcons.Today, Tab.WEEK to AppIcons.Week, Tab.SHOPPING to AppIcons.Cart, Tab.TASKS to AppIcons.List, Tab.HOME to AppIcons.Kitchen)
                for (t in Tab.entries.filter { it in icons }) {
                    NavigationBarItem(
                        selected = app.tab == t,
                        onClick = { app.tab = t },
                        icon = { Icon(icons.getValue(t), null) },
                        label = { Text(t.label) },
                        modifier = Modifier.testTag("tab:${t.name}"),
                    )
                }
            }
        },
        floatingActionButton = {
            if (app.tab == Tab.HOME) {
                when (app.homeSection) {
                    HomeSection.RECIPES -> FloatingActionButton(onClick = { app.open(Overlay.EditRecipe(null)) }, modifier = Modifier.testTag("fab")) { Icon(AppIcons.Add, "Új recept") }
                    HomeSection.INVENTORY -> FloatingActionButton(
                        onClick = { app.open(Overlay.EditInv(null, app.invPlace.orEmpty())) }, modifier = Modifier.testTag("fab"),
                    ) { Icon(AppIcons.Add, "Új tétel") }
                    HomeSection.MENU -> {}
                }
            } else if (app.tab != Tab.SHOPPING && app.tab != Tab.STATS) FloatingActionButton(
                onClick = { app.open(Overlay.EditTask(null, defaultCategory(app.tab), if (app.tab == Tab.TODAY) app.viewDay else null)) },
                modifier = Modifier.testTag("fab"),
            ) { Icon(AppIcons.Add, "Új feladat") }
        },
    ) { pad ->
        when (app.tab) {
            Tab.TODAY -> TodayScreen(app, data, pad)
            Tab.WEEK -> WeekScreen(app, data, pad)
            Tab.SHOPPING -> ShoppingScreen(app, data, pad)
            Tab.TASKS -> TasksScreen(app, data, pad)
            Tab.HOME -> HomeTabScreen(app, data, pad)
            Tab.STATS -> StatsScreen(app, data, pad)
        }
    }
}
