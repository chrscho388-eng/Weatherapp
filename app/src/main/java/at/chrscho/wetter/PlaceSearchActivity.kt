package at.chrscho.wetter

import android.appwidget.AppWidgetManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Kleines Suchfenster über dem Startbildschirm, geöffnet mit der Lupe im Widget. */
class PlaceSearchActivity : ComponentActivity() {
    private val vm: WeatherViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0)
        if (id == 0) { finish(); return }
        enableEdgeToEdge()
        setContent {
            val s by vm.state.collectAsStateWithLifecycle()
            var query by rememberSaveable { mutableStateOf("") }
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) {
                focus.requestFocus()
                if (query.isNotEmpty()) vm.search(query)
            }
            AppTheme(s.settings.theme) {
                Box(
                    Modifier.fillMaxSize()
                        .clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = "Schließen") { finish() }
                        .safeDrawingPadding().padding(16.dp),
                ) {
                    // Eigener Klick ohne Wirkung, damit Tippen in die Karte das Fenster nicht schließt.
                    Surface(
                        Modifier.fillMaxWidth().clickable(remember { MutableInteractionSource() }, indication = null) {},
                        shape = RoundedCornerShape(24.dp),
                    ) {
                        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
                            OutlinedTextField(
                                query, { query = it; vm.search(it) }, Modifier.fillMaxWidth().focusRequester(focus),
                                label = { Text("Ort für das Widget suchen") }, singleLine = true,
                            )
                            s.searchInfo?.let { Text(it, Modifier.padding(top = 10.dp), color = MaterialTheme.colorScheme.error) }
                            PlaceResults(s.results) { vm.addToWidget(it, id); finish() }
                        }
                    }
                }
            }
        }
    }
}
