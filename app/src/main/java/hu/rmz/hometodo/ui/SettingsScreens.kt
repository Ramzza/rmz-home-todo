package hu.rmz.hometodo.ui

import hu.rmz.hometodo.model.Hu
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import hu.rmz.hometodo.model.HomeData
import hu.rmz.hometodo.model.GENERAL_STORE
import hu.rmz.hometodo.model.Member
import hu.rmz.hometodo.model.Store
import hu.rmz.hometodo.sync.PairStage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun time(ms: Long): String =
    if (ms == 0L) "még soha" else SimpleDateFormat("MMM d. HH:mm", Locale.forLanguageTag("hu")).format(Date(ms))

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}

@Composable
private fun Small(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** Beállítások: tagok, ki vagyok, szinkron, párosítás, tartalék fájl. */
@Composable
fun SettingsScreen(app: AppState, data: HomeData, onExport: () -> Unit, onImport: () -> Unit, onBackup: () -> Unit = {}, onRestore: () -> Unit = {}, onShopImport: () -> Unit = {}) {
    val cfg by app.config.value.collectAsState()
    val status by app.sync.status.collectAsState()
    var editMember by remember { mutableStateOf<Member?>(null) }
    var newMember by remember { mutableStateOf(false) }
    var deviceName by remember(cfg.deviceName) { mutableStateOf(cfg.deviceName) }
    var confirmJoin by remember { mutableStateOf(false) }
    var editStore by remember { mutableStateOf<Store?>(null) }
    var newStore by remember { mutableStateOf(false) }
    val close = { app.close(Overlay.Settings) }
    BackHandler { close() }

    Scaffold(topBar = { AppBar("Beállítások", onBack = close) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().imePadding().verticalScroll(rememberScrollState())) {
            Section("Ki vagy ezen a telefonon?") {
                MemberPicker(data.liveMembers, cfg.myMemberId, onSelect = { app.setMe(it) }, anyLabel = "Nincs megadva")
                Small("A kipipált teendőknél és a bevásárlásnál ez a név rögzül.")
            }
            Section("A háztartás tagjai") {
                for (m in data.liveMembers) {
                    Row(Modifier.fillMaxWidth().clickable { editMember = m }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        MemberBadge(m)
                        Spacer(Modifier.width(10.dp))
                        Text(m.name + if (m.id == cfg.myMemberId) " (én)" else "", Modifier.weight(1f))
                        Small("Szerkesztés")
                    }
                }
                OutlinedButton(onClick = { newMember = true }) { Text("Új tag") }
            }
            Section("Automatikus tervezés") {
                Text("Napi keret személyenként: ${Hu.minutes(cfg.dailyCapMinutes)}")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (m in listOf(60, 90, 120, 150, 180, 240, 300, 360)) {
                        FilterChip(selected = cfg.dailyCapMinutes == m, onClick = { app.setDailyCap(m) }, label = { Text(Hu.minutes(m)) }, modifier = Modifier.testTag("cap:$m"))
                    }
                }
                Small("A Ma és a Hét nézet fejlécében a tervezés gomb (csillagok) az ismétlődő teendőket a helyükön hagyja. Az egyszerieket későbbre tolja, ha egy napon ennél több lenne, és előrehozza, ha marad szabad idő; a kiosztatlanokat ki is osztja.")
            }
            Section("Üzletek a bevásárlólistához") {
                for (s in data.liveStores) {
                    Row(Modifier.fillMaxWidth().clickable { editStore = s }.padding(vertical = 6.dp).testTag("store:${s.name}"), verticalAlignment = Alignment.CenterVertically) {
                        Text("🏬 ${s.name}", Modifier.weight(1f))
                        Small("Szerkesztés")
                    }
                }
                OutlinedButton(onClick = { newStore = true }) { Text("Új üzlet") }
                Small("Ha egy tételnél nem választasz üzletet, az „$GENERAL_STORE” csoportba kerül.")
            }
            Section("Bevásárlólista betöltése táblázatból") {
                Small("CSV fájl, pl. egy Google Táblázatból (Fájl → Letöltés → CSV). Az első sor a fejléc: pipa, mennyiség, mértékegység, tétel, kategória, üzlet; csak a „tétel” kötelező. A már meglévő tételek nem változnak. Elég az egyik telefonon betölteni, a másikra szinkronizálódik.")
                OutlinedButton(onClick = onShopImport, modifier = Modifier.testTag("shopImport")) { Text("CSV betöltése") }
            }
            Section("Szinkron a telefonok között") {
                Text(
                    when {
                        status.busy -> "Szinkronizálás…"
                        status.lastSyncAt > 0 -> "Utolsó szinkron: ${time(status.lastSyncAt)}" + (status.lastPeer?.let { " ($it)" } ?: "")
                        else -> "Ebben a munkamenetben még nem volt szinkron."
                    },
                )
                status.message?.let { Text(it, color = if (status.error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodySmall) }
                for ((_, p) in cfg.peers) Small("• ${p.name}: ${p.host ?: "?"} — ${time(p.lastSync)}")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { app.sync.syncNow() }, enabled = !status.busy) { Text("Szinkronizálás most") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Háttérszinkron")
                        Small("Értesítéssel futó szolgáltatás, így a másik telefon akkor is eléri ezt, ha az alkalmazás be van zárva.")
                    }
                    Switch(checked = cfg.backgroundSync, onCheckedChange = { app.setBackgroundSync(it) })
                }
                HorizontalDivider()
                Button(onClick = { app.open(Overlay.PairHost) }, modifier = Modifier.fillMaxWidth()) { Text("Új telefon párosítása") }
                TextButton(onClick = { confirmJoin = true }) { Text("Ez a telefon csatlakozzon egy másik háztartáshoz…") }
                OutlinedTextField(
                    deviceName, { deviceName = it }, label = { Text("A telefon neve (a másik telefonon így látszik)") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    trailingIcon = { if (deviceName != cfg.deviceName) TextButton(onClick = { app.setDeviceName(deviceName) }) { Text("Mentés") } },
                )
                Small("Szerver és felhő nélkül, a közös Wi-Fi hálózaton. Minden üzenet AES-256-GCM-mel titkosított és hitelesített; a kulcs csak a párosított telefonokon van, az Android Keystore védi.")
            }
            Section("Biztonsági mentés") {
                Small("Az összes adat (teendők, elvégzések, bevásárlólista, receptek, leltár, menü) olvasható JSON fájlba. Egy újabb alkalmazásverzióba vagy újratelepítés után is betölthető; betöltéskor összefésül, így az azóta történt módosítások nem vesznek el. A fájl nem titkosított.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onBackup, modifier = Modifier.testTag("backupExport")) { Text("Mentés fájlba") }
                    OutlinedButton(onClick = onRestore, modifier = Modifier.testTag("backupImport")) { Text("Betöltés") }
                }
                Small("Frissítéskor az alkalmazás a régi adatfájlról magától is készít egy másolatot.")
            }
            Section("Tartalék: titkosított fájl") {
                Small("Ha nem vagytok egy hálózaton: küldd át a titkosított exportot (pl. Signalon), és a másik telefonon importáld. Csak párosított telefon tudja megnyitni.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onExport) { Text("Export küldése") }
                    OutlinedButton(onClick = onImport) { Text("Importálás") }
                }
            }
            Spacer(Modifier.height(32.dp))
        }
    }

    if (newMember || editMember != null) MemberDialog(app, editMember, data) { newMember = false; editMember = null }
    if (newStore) StoreNameDialog("Új üzlet", "", onDone = { newStore = false }) { n -> app.store.edit { addStore(n) } }
    editStore?.let { s ->
        StoreNameDialog(
            "Üzlet szerkesztése", s.name, onDone = { editStore = null },
            onDelete = { app.store.edit { deleteStore(s.id) } },
        ) { n -> app.store.edit { renameStore(s.id, n) } }
    }
    if (confirmJoin) AlertDialog(
        onDismissRequest = { confirmJoin = false },
        title = { Text("Csatlakozás másik háztartáshoz") },
        text = { Text("A telefon átveszi a másik telefon háztartását. Az itteni teendők összefésülődnek az ottaniakkal. A jelenlegi párosítások megszűnnek ezen a telefonon.") },
        confirmButton = { TextButton(onClick = { confirmJoin = false; app.open(Overlay.PairJoin) }) { Text("Tovább") } },
        dismissButton = { TextButton(onClick = { confirmJoin = false }) { Text("Mégse") } },
    )
}

@Composable
private fun MemberDialog(app: AppState, m: Member?, data: HomeData, onDone: () -> Unit) {
    var name by remember { mutableStateOf(m?.name ?: "") }
    val used = data.liveMembers.map { it.color }.toSet()
    var color by remember { mutableStateOf(m?.color ?: MemberPalette.firstOrNull { it !in used } ?: MemberPalette[0]) }
    var confirmDelete by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(if (m == null) "Új tag" else "Tag szerkesztése") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Név") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MemberPalette.forEach { c ->
                        Box(
                            Modifier.size(32.dp).clip(CircleShape).background(Color(c))
                                .border(3.dp, if (c == color) MaterialTheme.colorScheme.onSurface else Color.Transparent, CircleShape)
                                .clickable { color = c },
                        )
                    }
                }
                if (m != null) TextButton(onClick = { confirmDelete = true }) { Text("Tag törlése", color = MaterialTheme.colorScheme.error) }
                if (confirmDelete) Small("Biztos? A neki kiosztott teendők „Bárki” teendők lesznek. Érintsd meg újra a Törlés gombot.")
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = {
                if (m == null) app.store.edit { addMember(name, color) } else app.store.edit { updateMember(m.id, name, color) }
                onDone()
            }) { Text("Mentés") }
        },
        dismissButton = {
            if (confirmDelete && m != null) TextButton(onClick = {
                app.store.edit { deleteMember(m.id) }
                if (app.me == m.id) app.setMe(null)
                onDone()
            }) { Text("Törlés", color = MaterialTheme.colorScheme.error) }
            else TextButton(onClick = onDone) { Text("Mégse") }
        },
    )
}

/** Első indítás: háztartás létrehozása vagy csatlakozás. */
@Composable
fun SetupScreen(app: AppState, onRestore: () -> Unit = {}) {
    var me by rememberSaveable { mutableStateOf("") }
    var partner by rememberSaveable { mutableStateOf("") }
    var samples by rememberSaveable { mutableStateOf(true) }
    Scaffold(topBar = { AppBar("Otthoni teendők") }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().imePadding().verticalScroll(rememberScrollState())) {
            Text(
                "Közös házimunka, célok és bevásárlólista két (vagy több) telefonon, szerver nélkül.",
                Modifier.padding(16.dp),
                style = MaterialTheme.typography.bodyLarge,
            )
            Section("Új háztartás") {
                OutlinedTextField(me, { me = it }, label = { Text("A neved") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("myName"),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words))
                OutlinedTextField(partner, { partner = it }, label = { Text("Társad neve (nem kötelező)") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("partnerName"),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(samples, { samples = it })
                    Text("Példa feladatok (mosogatás, porszívózás, bevásárlás…)")
                }
                Button(onClick = { app.createHousehold(me, partner, samples) }, enabled = me.isNotBlank(), modifier = Modifier.fillMaxWidth().testTag("create")) {
                    Text("Létrehozás")
                }
            }
            Section("Csatlakozás") {
                Small("Már használja valaki a háztartásban? Párosítsd ezt a telefont az övéhez (ugyanazon a Wi-Fi-n).")
                OutlinedButton(onClick = { app.open(Overlay.PairJoin) }, modifier = Modifier.fillMaxWidth()) { Text("Csatlakozás egy meglévő telefonhoz") }
            }
            Section("Visszaállítás mentésből") {
                Small("Újratelepítés után: a korábban mentett JSON fájlból minden adat visszakerül, és új háztartás jön létre. Utána a másik telefont újra párosítani kell.")
                OutlinedButton(onClick = onRestore, modifier = Modifier.fillMaxWidth().testTag("restore")) { Text("Mentés betöltése…") }
            }
        }
    }
}

@Composable
private fun SasBlock(sas: String, peer: String?, onAnswer: (Boolean) -> Unit) {
    Text("Ellenőrző kód", style = MaterialTheme.typography.titleMedium)
    Text(sas, fontSize = 44.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, modifier = Modifier.testTag("sas"))
    Small("Hasonlítsd össze a ${peer ?: "másik"} telefonon látható kóddal. Csak akkor fogadd el, ha pontosan egyezik — így biztos, hogy senki nem ékelődött közétek.")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { onAnswer(true) }) { Text("Egyezik") }
        OutlinedButton(onClick = { onAnswer(false) }) { Text("Nem egyezik") }
    }
}

/** A meglévő telefon oldala: várja az új telefont (R11). */
@Composable
fun PairHostScreen(app: AppState) {
    val p by app.sync.pairing.collectAsState()
    DisposableEffect(Unit) {
        app.sync.startHosting()
        onDispose { app.sync.endPairing() }
    }
    val close = { app.close(Overlay.PairHost) }
    BackHandler { close() }
    Scaffold(topBar = { AppBar("Új telefon párosítása", onBack = close) }) { pad ->
        Column(Modifier.padding(pad).padding(16.dp).fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (p.stage) {
                PairStage.CONFIRM -> SasBlock(p.sas ?: "", p.peerName) { app.sync.answerHost(it) }
                PairStage.WAIT_OTHER -> { CircularProgressIndicator(); Text("Kulcs átadása…") }
                PairStage.SUCCESS -> {
                    Text("✓ ${p.message}", style = MaterialTheme.typography.titleMedium)
                    Button(onClick = close) { Text("Kész") }
                }
                PairStage.FAILED -> {
                    Text(p.message ?: "Sikertelen", color = MaterialTheme.colorScheme.error)
                    Button(onClick = { app.sync.startHosting() }) { Text("Újra") }
                }
                else -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(24.dp))
                        Spacer(Modifier.width(12.dp))
                        Text("Várakozás a másik telefonra…", style = MaterialTheme.typography.titleMedium)
                    }
                    Text("1. A másik telefon legyen ugyanazon a Wi-Fi-n.\n2. Ott nyisd meg az alkalmazást → „Csatlakozás egy meglévő telefonhoz”.\n3. Válaszd ki ezt a telefont: ${app.config.value.value.deviceName}.")
                    val addrs = app.sync.localAddresses()
                    if (addrs.isNotEmpty()) Small("Ha nem jelenik meg a listában, kézzel is megadható: ${addrs.joinToString(" / ")}, port ${app.sync.port ?: "?"}")
                }
            }
        }
    }
}

/** Az új telefon oldala: megkeresi a meglévőt, és átveszi a háztartást (R10, R11). */
@Composable
fun PairJoinScreen(app: AppState, data: HomeData) {
    val p by app.sync.pairing.collectAsState()
    val found by app.sync.found.collectAsState()
    val cfg by app.config.value.collectAsState()
    var manualHost by rememberSaveable { mutableStateOf("") }
    var manualPort by rememberSaveable { mutableStateOf("47821") }
    DisposableEffect(Unit) {
        app.sync.startScan()
        onDispose { app.sync.endPairing() }
    }
    val close = { app.close(Overlay.PairJoin) }
    BackHandler { close() }
    Scaffold(topBar = { AppBar("Csatlakozás", onBack = close) }) { pad ->
        Column(Modifier.padding(pad).padding(16.dp).fillMaxSize().imePadding().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (p.stage) {
                PairStage.CONNECTING -> { CircularProgressIndicator(); Text("Kapcsolódás: ${p.peerName}…") }
                PairStage.CONFIRM -> SasBlock(p.sas ?: "", p.peerName) { app.sync.answerJoin(it) }
                PairStage.WAIT_OTHER -> { CircularProgressIndicator(); Text("Várakozás a jóváhagyásra a ${p.peerName ?: "másik"} telefonon…") }
                PairStage.SUCCESS -> {
                    LaunchedOnce { app.joined() }
                    Text("✓ ${p.message}", style = MaterialTheme.typography.titleMedium)
                    Text("Ki vagy te a háztartásban?", style = MaterialTheme.typography.titleSmall)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        data.liveMembers.forEach { m ->
                            FilterChip(selected = cfg.myMemberId == m.id, onClick = { app.setMe(m.id) }, label = { Text(m.name) }, leadingIcon = { MemberBadge(m, 18) })
                        }
                    }
                    var myName by remember { mutableStateOf("") }
                    Small("Nem vagy a listán? Add meg a neved:")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(myName, { myName = it }, singleLine = true, modifier = Modifier.weight(1f))
                        TextButton(enabled = myName.isNotBlank(), onClick = {
                            val used = data.liveMembers.map { it.color }.toSet()
                            var id: String? = null
                            app.store.edit { id = addMember(myName, MemberPalette.firstOrNull { it !in used } ?: MemberPalette[0]) }
                            app.setMe(id)
                            myName = ""
                        }) { Text("Felvétel") }
                    }
                    Button(onClick = close, enabled = cfg.myMemberId != null, modifier = Modifier.fillMaxWidth()) { Text("Kész") }
                }
                PairStage.FAILED -> {
                    Text(p.message ?: "Sikertelen", color = MaterialTheme.colorScheme.error)
                    Button(onClick = { app.sync.endPairing(); app.sync.startScan() }) { Text("Újra") }
                }
                else -> {
                    Text("A másik telefonon: Beállítások → „Új telefon párosítása”. Utána válaszd ki itt:", style = MaterialTheme.typography.bodyLarge)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Small("Keresés a helyi hálózaton…")
                    }
                    for (f in found) {
                        Card(Modifier.fillMaxWidth().clickable { app.sync.join(f.host, f.port, f.name) }) {
                            Column(Modifier.padding(14.dp)) {
                                Text(f.name, style = MaterialTheme.typography.titleMedium)
                                Small("${f.host}:${f.port}")
                            }
                        }
                    }
                    HorizontalDivider()
                    Small("Ha nem jelenik meg, add meg a másik telefonon látható címet:")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(manualHost, { manualHost = it.trim() }, label = { Text("IP cím") }, singleLine = true, modifier = Modifier.weight(1f),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                        OutlinedTextField(manualPort, { manualPort = it.filter(Char::isDigit).take(5) }, label = { Text("Port") }, singleLine = true, modifier = Modifier.width(100.dp),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    }
                    OutlinedButton(
                        enabled = manualHost.isNotBlank() && manualPort.toIntOrNull() != null,
                        onClick = { app.sync.join(manualHost, manualPort.toInt(), manualHost) },
                    ) { Text("Kapcsolódás") }
                }
            }
        }
    }
}

@Composable
private fun LaunchedOnce(block: () -> Unit) {
    androidx.compose.runtime.LaunchedEffect(Unit) { block() }
}
