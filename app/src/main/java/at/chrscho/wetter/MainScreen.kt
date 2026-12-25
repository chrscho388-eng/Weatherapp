package at.chrscho.wetter

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

private val Soft = Color.White.copy(alpha = .88f)
private val Glass = Color.White.copy(alpha = .13f)
private val RainBlue = Color(0xFFCBE8FF)
private val Sun = Color(0xFFFFD54A)

@Composable
fun MainScreen(
    s: UiState, dark: Boolean, select: (String) -> Unit, refresh: () -> Unit, places: () -> Unit, settings: () -> Unit,
) {
    val w = s.weather
    val now = w?.now()
    val sky = if (now == null) Sky.CLOUD_NIGHT else skyOf(now.code, now.isDay)
    val shade = if (dark) Color.Black.copy(alpha = .28f) else Color.Transparent
    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Box(
            Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(sky.top), Color(sky.bottom)))).background(shade)
        ) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).safeDrawingPadding().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) { s.places.forEach { p -> Pill(p.name, p.id == s.selected.id) { select(p.id) } } }
                    if (s.loading) {
                        Box(Modifier.size(48.dp), Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(22.dp), Color.White, 2.dp)
                        }
                    } else IconButton(refresh) { Icon(Icons.Filled.Refresh, "Aktualisieren") }
                    IconButton(places) { Icon(Icons.Filled.Search, "Orte suchen und verwalten") }
                    IconButton(settings) { Icon(Icons.Filled.Settings, "Einstellungen") }
                }
                s.error?.let { e ->
                    Card {
                        Text(e)
                        TextButton(refresh) { Text("Erneut versuchen", color = Color.White, fontWeight = FontWeight.Bold) }
                    }
                }
                val days = w?.nextDays().orEmpty()
                if (w == null || now == null || days.isEmpty()) {
                    if (s.error == null) {
                        Text("Wetter wird geladen …", Modifier.fillMaxWidth().padding(top = 120.dp), textAlign = TextAlign.Center)
                    }
                } else {
                    Hero(s, w, now, days[0])
                    Hourly(s.settings, w.nextHours(24), true)
                    DayList(s.settings, w, days)
                    SunCard(w, days[0])
                    Details(s.settings, now, days[0])
                    Text("Wetterdaten: Open-Meteo.com", Modifier.fillMaxWidth(), Soft, 12.sp, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
private fun Card(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Glass).padding(16.dp), content = content)

@Composable
private fun Pill(text: String, selected: Boolean, onClick: () -> Unit) = Box(
    Modifier.height(40.dp).clip(RoundedCornerShape(20.dp)).background(if (selected) Color.White else Glass)
        .selectable(selected, role = Role.Tab, onClick = onClick).padding(horizontal = 14.dp),
    Alignment.Center,
) { Text(text, color = if (selected) Color(0xFF1B2A41) else Color.White, fontSize = 14.sp, maxLines = 1) }

@Composable
private fun Hero(s: UiState, w: Weather, now: Current, today: Day) = Column(
    Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally,
) {
    val u = s.settings
    Image(painterResource(iconOf(now.code, now.isDay)), null, Modifier.size(108.dp))
    Text(u.temp(now.temp), fontSize = 84.sp, lineHeight = 92.sp, fontWeight = FontWeight.Light)
    Text(codeText(now.code), fontSize = 20.sp)
    Text(
        "H ${u.temp(today.max)}  T ${u.temp(today.min)}, gefühlt ${u.temp(now.feels)}",
        Modifier.padding(top = 4.dp), Soft, 15.sp,
    )
    Text("Stand ${hm(w.localNow(w.fetched))}", Modifier.padding(top = 4.dp), Soft, 12.sp)
}

@Composable
private fun Hourly(s: Settings, hours: List<Hour>, fromNow: Boolean) {
    if (hours.size < 2) return
    var metric by rememberSaveable { mutableIntStateOf(0) }
    val content: @Composable ColumnScope.() -> Unit = {
        if (fromNow) Text("Nächste 24 Stunden", fontWeight = FontWeight.Medium)
        Row(Modifier.padding(vertical = 12.dp).horizontalScroll(rememberScrollState())) {
            hours.forEachIndexed { i, h ->
                Column(Modifier.width(54.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (fromNow && i == 0) "Jetzt" else "%02d".format(h.time.hour), color = Soft, fontSize = 13.sp)
                    Image(painterResource(iconOf(h.code, h.isDay)), codeText(h.code), Modifier.padding(vertical = 4.dp).size(32.dp))
                    Text(s.temp(h.temp), fontWeight = FontWeight.Medium)
                    Text("${h.rainProb} %", color = RainBlue, fontSize = 12.sp)
                }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Temperatur", "Regen", "Wind", "Gefühlt").forEachIndexed { i, n -> Pill(n, metric == i) { metric = i } }
        }
        val values = hours.map {
            when (metric) {
                0 -> s.tempValue(it.temp)
                1 -> it.rainProb.toDouble()
                2 -> s.windValue(it.wind)
                else -> s.tempValue(it.feels)
            }.toFloat()
        }
        val unit = when (metric) { 1 -> " %"; 2 -> " ${s.windName}"; else -> "°" }
        val color = when (metric) { 1 -> Color(0xFF8FD0FF); 2 -> Color(0xFF9FE1CB); else -> Sun }
        Chart(hours, values, unit, color, metric)
    }
    if (fromNow) Card(content = content) else Column(content = content)
}

private val CHART_PAD = 12.dp

@Composable
private fun Chart(hours: List<Hour>, values: List<Float>, unit: String, color: Color, metric: Int) {
    var picked by remember(hours.first().time) { mutableIntStateOf(0) }
    val sel = picked.coerceIn(0, hours.lastIndex)
    val extra = if (metric == 1) ", ${mm(hours[sel].rain)}" else ""
    val label = "${hm(hours[sel].time)} Uhr: ${minus(values[sel].roundToInt())}$unit$extra"
    Text(label, Modifier.padding(top = 12.dp), fontWeight = FontWeight.Medium)
    val measurer = rememberTextMeasurer()
    val style = TextStyle(Color.White, 12.sp)
    val lo = values.min()
    val hi = values.max()
    val description = "Verlauf von ${minus(lo.roundToInt())} bis ${minus(hi.roundToInt())}$unit"
    Canvas(
        Modifier.fillMaxWidth().height(150.dp).semantics { contentDescription = description }
            .pointerInput(hours) {
                detectTapGestures { picked = nearestPoint(it.x, size.width.toFloat(), CHART_PAD.toPx(), hours.lastIndex) }
            }
            .pointerInput(hours) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    picked = nearestPoint(change.position.x, size.width.toFloat(), CHART_PAD.toPx(), hours.lastIndex)
                }
            }
    ) {
        val pad = CHART_PAD.toPx()
        val top = 14.dp.toPx()
        val base = size.height - 24.dp.toPx()
        // Regen immer auf der Skala 0 bis 100 %, sonst auf den Wertebereich gestreckt.
        val min = if (metric == 1) 0f else lo
        val span = if (metric == 1) 100f else (hi - lo).coerceAtLeast(1f)
        val low = if (metric == 1) base else base - 14.dp.toPx()
        fun point(i: Int) = Offset(
            pad + i * (size.width - 2 * pad) / hours.lastIndex, low - (values[i] - min) / span * (low - top),
        )
        val line = Path().apply {
            moveTo(point(0).x, point(0).y)
            for (i in 1..hours.lastIndex) {
                val a = point(i - 1)
                val b = point(i)
                val mid = (a.x + b.x) / 2
                cubicTo(mid, a.y, mid, b.y, b.x, b.y)
            }
        }
        val area = Path().apply {
            addPath(line)
            lineTo(point(hours.lastIndex).x, base)
            lineTo(point(0).x, base)
            close()
        }
        drawPath(area, Brush.verticalGradient(listOf(color.copy(alpha = .45f), color.copy(alpha = 0f)), top, base))
        drawPath(line, color, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
        val p = point(sel)
        drawLine(Color.White.copy(alpha = .5f), Offset(p.x, top), Offset(p.x, base), 1.dp.toPx())
        drawCircle(Color.White, 5.dp.toPx(), p)
        for (i in hours.indices step 4) {
            val t = measurer.measure("%02d".format(hours[i].time.hour), style)
            val x = (point(i).x - t.size.width / 2f).coerceIn(0f, size.width - t.size.width)
            drawText(t, topLeft = Offset(x, size.height - t.size.height))
        }
    }
}

@Composable
private fun DayList(s: Settings, w: Weather, days: List<Day>) = Card {
    var open by rememberSaveable { mutableStateOf("") }
    val today = w.localNow().toLocalDate()
    val lo = days.minOf { it.min }
    val span = (days.maxOf { it.max } - lo).coerceAtLeast(1.0)
    Text("Heute und die nächsten 5 Tage", Modifier.padding(bottom = 6.dp), fontWeight = FontWeight.Medium)
    days.forEach { d ->
        val key = d.date.toString()
        Row(
            Modifier.fillMaxWidth().clickable(onClickLabel = "Stundenverlauf") { open = if (open == key) "" else key }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(dayName(d.date, today), Modifier.width(52.dp))
            Image(painterResource(iconOf(d.code, true)), codeText(d.code), Modifier.size(32.dp))
            Text("${d.rainProb} %", Modifier.width(52.dp), RainBlue, 13.sp, textAlign = TextAlign.Center)
            Text(s.temp(d.min), Modifier.width(38.dp), Soft, textAlign = TextAlign.End)
            Canvas(Modifier.weight(1f).padding(horizontal = 8.dp).height(6.dp)) {
                val r = CornerRadius(size.height / 2)
                drawRoundRect(Color.White.copy(alpha = .2f), cornerRadius = r)
                val x = ((d.min - lo) / span).toFloat() * size.width
                val width = (((d.max - d.min) / span).toFloat() * size.width).coerceAtLeast(size.height)
                drawRoundRect(
                    Brush.horizontalGradient(listOf(Color(0xFF8FD0FF), Sun), 0f, size.width),
                    Offset(x.coerceAtMost(size.width - width), 0f), Size(width, size.height), r,
                )
            }
            Text(s.temp(d.max), Modifier.width(38.dp), fontWeight = FontWeight.Medium)
        }
        if (open == key) {
            Text(
                "${codeText(d.code)}. Niederschlag ${mm(d.rain)}, Wind bis ${s.wind(d.wind)}, UV ${d.uv.roundToInt()}",
                Modifier.padding(bottom = 4.dp), Soft, 13.sp,
            )
            Hourly(s, w.hoursOf(d.date), false)
        }
    }
}

@Composable
private fun SunCard(w: Weather, d: Day) {
    val rise = d.sunrise ?: return
    val set = d.sunset ?: return
    val progress = sunProgress(d, w.localNow())
    Card {
        Text("Sonne", fontWeight = FontWeight.Medium)
        Canvas(Modifier.fillMaxWidth().height(96.dp).padding(top = 12.dp)) {
            val base = size.height - 6.dp.toPx()
            val a = Offset(size.width * .1f, base)
            val b = Offset(size.width * .9f, base)
            val ctrl = Offset(size.width / 2, -base * .8f)
            val arc = Path().apply { moveTo(a.x, a.y); quadraticTo(ctrl.x, ctrl.y, b.x, b.y) }
            val faint = Color.White.copy(alpha = .4f)
            drawLine(faint, Offset(0f, base), Offset(size.width, base), 1.dp.toPx())
            drawPath(arc, faint, style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 12f))))
            if (progress != null) {
                val q = 1 - progress
                val x = q * q * a.x + 2 * q * progress * ctrl.x + progress * progress * b.x
                val y = q * q * a.y + 2 * q * progress * ctrl.y + progress * progress * b.y
                drawCircle(Sun.copy(alpha = .3f), 15.dp.toPx(), Offset(x, y))
                drawCircle(Sun, 9.dp.toPx(), Offset(x, y))
            }
        }
        Row {
            Text("Aufgang ${hm(rise)}", color = Soft, fontSize = 13.sp)
            Spacer(Modifier.weight(1f))
            Text("Untergang ${hm(set)}", color = Soft, fontSize = 13.sp)
        }
    }
}

@Composable
private fun Details(s: Settings, n: Current, d: Day) {
    val items = listOfNotNull(
        "Wind" to s.wind(n.wind) + (n.windDir?.let { " " + compass(it) } ?: ""),
        n.gusts?.let { "Böen" to s.wind(it) },
        "Luftfeuchte" to "${n.humidity} %",
        n.pressure?.let { "Luftdruck" to "${it.roundToInt()} hPa" },
        "Niederschlag heute" to mm(d.rain),
        "UV-Index" to "${d.uv.roundToInt()}",
    )
    items.chunked(2).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            row.forEach { (k, v) ->
                Card(Modifier.weight(1f)) {
                    Text(k, color = Soft, fontSize = 13.sp)
                    Text(v, fontSize = 20.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}
