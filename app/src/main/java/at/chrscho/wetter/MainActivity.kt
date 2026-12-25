package at.chrscho.wetter

import android.Manifest
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {
    private val vm: WeatherViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) openPlace(intent)
        setContent {
            val s by vm.state.collectAsStateWithLifecycle()
            var screen by rememberSaveable { mutableStateOf("main") }
            val dark = isDark(s.settings.theme)
            androidx.compose.runtime.LaunchedEffect(screen, dark) {
                val t = android.graphics.Color.TRANSPARENT
                val style = if (screen == "main" || dark) SystemBarStyle.dark(t) else SystemBarStyle.light(t, t)
                enableEdgeToEdge(style, style)
            }
            AppTheme(s.settings.theme) {
                val closeWidgetPlaces = { vm.search(""); screen = "settings" }
                BackHandler(screen != "main") { if (screen == "widget") closeWidgetPlaces() else screen = "main" }
                when (screen) {
                    "places" -> PlacesScreen(s, vm) { screen = "main" }
                    "widget" -> WidgetPlacesScreen(s, vm, closeWidgetPlaces)
                    "settings" -> SettingsScreen(
                        s.settings, s.update, vm::save, vm::checkUpdate, vm::installUpdate, { screen = "widget" },
                    ) { screen = "main" }
                    else -> MainScreen(s, dark, vm::select, vm::refresh, { screen = "places" }, { screen = "settings" })
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openPlace(intent)
    }

    override fun onResume() {
        super.onResume()
        vm.onResume()
    }

    private fun openPlace(i: Intent?) {
        i?.getStringExtra(EXTRA_PLACE)?.let { if (it != vm.state.value.selected.id) vm.select(it) }
    }

    companion object { const val EXTRA_PLACE = "place" }
}

@Composable
fun isDark(theme: Int) = when (theme) { 1 -> false; 2 -> true; else -> isSystemInDarkTheme() }

@Composable
fun AppTheme(theme: Int, content: @Composable () -> Unit) =
    MaterialTheme(if (isDark(theme)) darkColorScheme() else lightColorScheme(), content = content)

@Composable
fun Section(title: String) = Text(
    title, Modifier.padding(top = 24.dp, bottom = 6.dp),
    color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall,
)

@Composable
fun Choice(title: String, sub: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected, onClick = null)
        Column(Modifier.padding(start = 14.dp)) {
            Text(title)
            if (sub.isNotEmpty()) {
                Text(sub, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun Page(title: String, back: () -> Unit, content: @Composable () -> Unit) {
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") }
                Text(title, Modifier.padding(start = 4.dp), style = MaterialTheme.typography.titleLarge)
            }
            content()
        }
    }
}

@Composable
private fun PlacesScreen(s: UiState, vm: WeatherViewModel, back: () -> Unit) = Page("Orte", back) {
    var query by rememberSaveable { mutableStateOf("") }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) { vm.locate(); back() } else vm.locationDenied()
    }
    OutlinedTextField(
        query, { query = it; vm.search(it) }, Modifier.fillMaxWidth(),
        label = { Text("Ort suchen") }, singleLine = true,
    )
    FilledTonalButton({ ask.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }, Modifier.padding(top = 10.dp)) {
        Icon(Icons.Filled.LocationOn, null)
        Text("Aktueller Standort", Modifier.padding(start = 8.dp))
    }
    s.searchInfo?.let { Text(it, Modifier.padding(top = 10.dp), color = MaterialTheme.colorScheme.error) }
    if (s.results.isNotEmpty()) Section("Suchergebnisse")
    PlaceResults(s.results) { vm.add(it); back() }
    Section("Gespeicherte Orte")
    s.places.forEachIndexed { i, p ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable { vm.select(p.id); back() }.padding(vertical = 10.dp)) {
                Text(p.name, fontWeight = if (p.id == s.selected.id) FontWeight.Bold else FontWeight.Normal)
                Text(p.region, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            if (i > 0) IconButton({ vm.moveUp(p) }) { Icon(Icons.Filled.KeyboardArrowUp, "${p.name} nach oben") }
            if (s.places.size > 1) IconButton({ vm.remove(p) }) { Icon(Icons.Filled.Delete, "${p.name} entfernen") }
        }
        HorizontalDivider()
    }
}

@Composable
fun PlaceResults(results: List<Place>, pick: (Place) -> Unit) = Column {
    results.forEach { p ->
        Column(Modifier.fillMaxWidth().clickable { pick(p) }.padding(vertical = 10.dp)) { PlaceText(p) }
    }
}

@Composable
private fun PlaceText(p: Place) {
    Text(p.name)
    Text(p.region, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun WidgetPlacesScreen(s: UiState, vm: WeatherViewModel, back: () -> Unit) = Page("Orte im Widget", back) {
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    Text("Tippen auf den Ortsnamen im Widget wechselt in dieser Reihenfolge. Die Liste gilt für alle Widgets.")
    Section("Im Widget")
    s.widgetPlaces.forEachIndexed { i, p ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 10.dp)) { PlaceText(p) }
            if (i > 0) IconButton({ vm.moveUpInWidget(p) }) { Icon(Icons.Filled.KeyboardArrowUp, "${p.name} nach oben") }
            if (s.widgetPlaces.size > 1) {
                IconButton({ vm.removeFromWidget(p) }) { Icon(Icons.Filled.Close, "${p.name} aus dem Widget entfernen") }
            }
        }
        HorizontalDivider()
    }
    val others = s.places.filter { p -> s.widgetPlaces.none { it.id == p.id } }
    if (others.isNotEmpty()) Section("Weitere Orte aus der App")
    others.forEach { p ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 10.dp)) { PlaceText(p) }
            IconButton({ vm.addToWidget(p) }) { Icon(Icons.Filled.Add, "${p.name} ins Widget aufnehmen") }
        }
        HorizontalDivider()
    }
    if (searching) {
        OutlinedTextField(
            query, { query = it; vm.search(it) }, Modifier.fillMaxWidth().padding(top = 16.dp),
            label = { Text("Ort suchen") }, singleLine = true,
        )
        s.searchInfo?.let { Text(it, Modifier.padding(top = 10.dp), color = MaterialTheme.colorScheme.error) }
        PlaceResults(s.results) { vm.addToWidget(it); query = ""; searching = false }
    } else {
        androidx.compose.material3.Button({ searching = true }, Modifier.fillMaxWidth().padding(vertical = 16.dp)) {
            Text("Ort suchen und hinzufügen")
        }
    }
}

@Composable
private fun Chips(options: List<String>, selected: Int, onSelect: (Int) -> Unit) =
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { i, o -> FilterChip(i == selected, { onSelect(i) }, { Text(o) }) }
    }

@Composable
private fun SettingsScreen(
    s: Settings, u: UpdateState, save: (Settings) -> Unit, check: () -> Unit, install: () -> Unit,
    widgetPlaces: () -> Unit, back: () -> Unit,
) = Page("Einstellungen", back) {
    Section("Temperatur")
    Chips(listOf("°C", "°F"), if (s.fahrenheit) 1 else 0) { save(s.copy(fahrenheit = it == 1)) }
    Section("Wind")
    Chips(WIND_UNITS, s.windUnit) { save(s.copy(windUnit = it)) }
    Section("Design")
    Chips(listOf("Wie System", "Hell", "Dunkel"), s.theme) { save(s.copy(theme = it)) }
    Section("Aktualisierung im Hintergrund")
    val steps = listOf(30, 60, 180)
    Chips(listOf("30 min", "1 Stunde", "3 Stunden"), steps.indexOf(s.intervalMin)) { save(s.copy(intervalMin = steps[it])) }
    Section("Widget")
    Text("Ansicht und Ort legst du beim Hinzufügen fest. Später: Widget lange drücken und Einstellungen wählen.")
    FilledTonalButton(widgetPlaces, Modifier.padding(top = 8.dp)) { Text("Orte im Widget") }
    Section("App-Version")
    val c = androidx.compose.ui.platform.LocalContext.current
    Text("Installiert: ${remember { Updater.installed(c) }}")
    androidx.compose.material3.Button(
        if (u.version == null) check else install, Modifier.padding(top = 8.dp), enabled = !u.busy,
    ) { Text(if (u.version == null) "Nach Updates suchen" else "Version ${u.version} installieren") }
    u.info?.let { Text(it, Modifier.padding(top = 4.dp)) }
    Section("Datenquelle")
    Text("Wetterdaten von Open-Meteo.com, Lizenz CC BY 4.0", Modifier.padding(bottom = 32.dp))
}
