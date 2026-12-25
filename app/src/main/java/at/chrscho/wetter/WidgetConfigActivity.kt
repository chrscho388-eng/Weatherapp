package at.chrscho.wetter

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

class WidgetConfigActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0)
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        setResult(Activity.RESULT_CANCELED, result)
        if (id == 0) { finish(); return }
        enableEdgeToEdge()
        setContent {
            AppTheme(Store.settings(this@WidgetConfigActivity).theme) {
                var cfg by rememberSaveable { mutableStateOf(Store.widget(this@WidgetConfigActivity, id)) }
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp)) {
                        Text("Widget einrichten", style = MaterialTheme.typography.headlineSmall)
                        Section("Ansicht")
                        Choice("Umschaltbar", "Tage oder stündlich, größer und luftiger", !cfg.compact) { cfg = cfg.copy(compact = false) }
                        Choice("Kompakt", "Heute, 8 Stunden und 5 Tage gleichzeitig", cfg.compact) { cfg = cfg.copy(compact = true) }
                        Section("Ort")
                        Choice("Wie in der App", "Folgt dem dort gewählten Ort, bis du im Widget wechselst", cfg.placeId == "") { cfg = cfg.copy(placeId = "") }
                        Store.widgetPlaces(this@WidgetConfigActivity).forEach { p ->
                            Choice(p.name, p.region, cfg.placeId == p.id) { cfg = cfg.copy(placeId = p.id) }
                        }
                        Button(
                            onClick = {
                                Store.saveWidget(this@WidgetConfigActivity, id, cfg.copy(followApp = cfg.placeId == ""))
                                WeatherWidget.render(this@WidgetConfigActivity, AppWidgetManager.getInstance(this@WidgetConfigActivity), id)
                                RefreshWorker.schedule(this@WidgetConfigActivity)
                                RefreshWorker.runNow(this@WidgetConfigActivity)
                                setResult(Activity.RESULT_OK, result)
                                finish()
                            },
                            modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
                        ) { Text("Fertig") }
                    }
                }
            }
        }
    }
}
