package at.chrscho.wetter

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.view.View
import android.widget.RemoteViews

fun iconOf(code: Int, isDay: Boolean): Int = when (code) {
    0, 1 -> if (isDay) R.drawable.wx_sun else R.drawable.wx_moon
    2 -> if (isDay) R.drawable.wx_partly_day else R.drawable.wx_partly_night
    45, 48 -> R.drawable.wx_fog
    in 51..67, in 80..82 -> R.drawable.wx_rain
    in 71..77, 85, 86 -> R.drawable.wx_snow
    in 95..99 -> R.drawable.wx_thunder
    else -> R.drawable.wx_cloud
}

private fun backgroundOf(sky: Sky) = when (sky) {
    Sky.CLEAR_DAY -> R.drawable.bg_clear_day
    Sky.CLEAR_NIGHT -> R.drawable.bg_clear_night
    Sky.CLOUD_DAY -> R.drawable.bg_cloud_day
    Sky.CLOUD_NIGHT -> R.drawable.bg_cloud_night
    Sky.RAIN -> R.drawable.bg_rain
    Sky.SNOW -> R.drawable.bg_snow
    Sky.THUNDER -> R.drawable.bg_thunder
}

class WeatherWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { render(context, manager, it) }
        RefreshWorker.schedule(context)
        if (ids.any { Store.cached(context, Store.widgetPlace(context, it).id)?.isStale() != false }) {
            RefreshWorker.runNow(context)
        }
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        render(context, manager, id)

    override fun onDeleted(context: Context, ids: IntArray) = ids.forEach { Store.deleteWidget(context, it) }

    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0)
        if (id != 0 && (intent.action == ACTION_DAYS || intent.action == ACTION_HOURS)) {
            Store.saveWidget(context, id, Store.widget(context, id).copy(hourly = intent.action == ACTION_HOURS))
            render(context, AppWidgetManager.getInstance(context), id)
        } else if (id != 0 && intent.action == ACTION_NEXT) {
            val next = nextPlace(Store.widgetPlaces(context), Store.widgetPlace(context, id).id) ?: return
            Store.saveWidget(context, id, Store.widget(context, id).copy(placeId = next.id))
            render(context, AppWidgetManager.getInstance(context), id)
            if (Store.cached(context, next.id)?.isStale() != false) RefreshWorker.runNow(context)
        } else if (intent.action == ACTION_TICK) {
            updateAll(context)
        } else {
            super.onReceive(context, intent)
        }
    }

    companion object {
        private const val ACTION_DAYS = "at.chrscho.wetter.DAYS"
        private const val ACTION_HOURS = "at.chrscho.wetter.HOURS"
        private const val ACTION_NEXT = "at.chrscho.wetter.NEXT"
        private const val ACTION_TICK = "at.chrscho.wetter.TICK"
        private const val HOUR_COUNT = 8
        private const val TICK_MS = 30 * 60_000L

        /** Zeichnet zur nächsten halben oder vollen Stunde neu, auch ohne Netz und ohne das Gerät zu wecken. */
        private fun scheduleTick(c: Context) {
            val pi = PendingIntent.getBroadcast(
                c, 0, Intent(c, WeatherWidget::class.java).setAction(ACTION_TICK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val next = (System.currentTimeMillis() / TICK_MS + 1) * TICK_MS + 1_000
            c.getSystemService(AlarmManager::class.java).set(AlarmManager.RTC, next, pi)
        }

        fun ids(c: Context): IntArray =
            AppWidgetManager.getInstance(c).getAppWidgetIds(ComponentName(c, WeatherWidget::class.java))

        fun updateAll(c: Context) {
            val m = AppWidgetManager.getInstance(c)
            ids(c).forEach { render(c, m, it) }
        }

        fun render(c: Context, m: AppWidgetManager, id: Int) {
            scheduleTick(c)
            val cfg = Store.widget(c, id)
            val place = Store.widgetPlace(c, id)
            val w = Store.cached(c, place.id)
            val open = PendingIntent.getActivity(
                c, id, Intent(c, MainActivity::class.java).putExtra(MainActivity.EXTRA_PLACE, place.id),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val next = nextPlace(Store.widgetPlaces(c), place.id)
            val change = if (next == null) open else toggle(c, id, ACTION_NEXT)
            val days = w?.nextDays().orEmpty()
            if (w == null || days.isEmpty()) {
                val v = RemoteViews(c.packageName, R.layout.widget_empty)
                v.setTextViewText(R.id.w_empty, "${place.name}: noch keine Daten. Tippen zum Öffnen.")
                v.setOnClickPendingIntent(android.R.id.background, open)
                v.setViewVisibility(R.id.w_change, if (next == null) View.GONE else View.VISIBLE)
                v.setTextViewText(R.id.w_change, "Weiter zu ${next?.name}")
                v.setOnClickPendingIntent(R.id.w_change, change)
                m.updateAppWidget(id, v)
                return
            }
            val s = Store.settings(c)
            val opt = m.getAppWidgetOptions(id)
            val height = opt.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).let { if (it == 0) 150 else it }
            val width = opt.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).let { if (it == 0) 340 else it }
            val now = w.now()
            val v = RemoteViews(c.packageName, if (cfg.compact) R.layout.widget_a else R.layout.widget_b)
            v.setInt(android.R.id.background, "setBackgroundResource", backgroundOf(skyOf(now.code, now.isDay)))
            v.setOnClickPendingIntent(android.R.id.background, open)
            v.setTextViewText(R.id.w_place, place.name)
            v.setTextViewCompoundDrawablesRelative(R.id.w_place, 0, 0, if (next == null) 0 else R.drawable.ic_next, 0)
            v.setOnClickPendingIntent(R.id.w_change, change)
            v.setContentDescription(R.id.w_place, if (next == null) place.name else "${place.name}, tippen für ${next.name}")
            v.setTextViewText(R.id.w_temp, s.temp(now.temp))
            v.setImageViewResource(R.id.w_icon, iconOf(now.code, now.isDay))

            if (cfg.compact) {
                v.setTextViewText(R.id.w_range, "${s.temp(days[0].max)} / ${s.temp(days[0].min)}")
                v.setTextViewText(R.id.w_rain, "Regen ${days[0].rainProb} %")
                v.setViewVisibility(R.id.w_rain, if (height >= 135) View.VISIBLE else View.GONE)
                val count = ((width - 108) / 27).coerceIn(4, HOUR_COUNT)
                fillHours(c, v, R.id.w_hours, w, s, count, small = true, rain = false)
                fillDays(c, v, R.id.w_days, days.drop(1), w, s, small = true, rain = height >= 185, sub = height >= 150)
            } else {
                v.setTextViewText(R.id.w_info, "${hm(w.localNow(w.fetched))} · ${codeText(now.code)}")
                v.setInt(R.id.w_tdays, "setBackgroundResource", if (cfg.hourly) R.drawable.pill_off else R.drawable.pill_on)
                v.setInt(R.id.w_thours, "setBackgroundResource", if (cfg.hourly) R.drawable.pill_on else R.drawable.pill_off)
                val on = 0xFF1B2A41.toInt()
                val off = 0xFFFFFFFF.toInt()
                v.setTextColor(R.id.w_tdays, if (cfg.hourly) off else on)
                v.setTextColor(R.id.w_thours, if (cfg.hourly) on else off)
                v.setOnClickPendingIntent(
                    R.id.w_search,
                    PendingIntent.getActivity(
                        c, id,
                        Intent(c, PlaceSearchActivity::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    ),
                )
                v.setOnClickPendingIntent(R.id.w_tdays, toggle(c, id, ACTION_DAYS))
                v.setOnClickPendingIntent(R.id.w_thours, toggle(c, id, ACTION_HOURS))
                val rain = height >= 110
                if (cfg.hourly) {
                    fillHours(c, v, R.id.w_cols, w, s, ((width - 24) / 36).coerceIn(5, HOUR_COUNT), small = false, rain = rain)
                } else {
                    fillDays(c, v, R.id.w_cols, days, w, s, small = false, rain = rain, sub = true)
                }
            }
            m.updateAppWidget(id, v)
        }

        private fun toggle(c: Context, id: Int, action: String) = PendingIntent.getBroadcast(
            c, id,
            Intent(c, WeatherWidget::class.java).setAction(action).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        /** Höchstwert fett, Tiefstwert kleiner und heller daneben. */
        private fun highLow(high: String, low: String?): CharSequence = SpannableStringBuilder(high).apply {
            setSpan(StyleSpan(Typeface.BOLD), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (low != null) {
                val start = length
                append(" ").append(low)
                setSpan(RelativeSizeSpan(.8f), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(ForegroundColorSpan(0xCCFFFFFF.toInt()), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }

        private fun column(c: Context, small: Boolean, label: String, icon: Int, main: String, sub: String?, rain: String?) =
            RemoteViews(c.packageName, if (small) R.layout.widget_col_small else R.layout.widget_col).apply {
                setTextViewText(R.id.c_label, label)
                setImageViewResource(R.id.c_icon, icon)
                if (small) {
                    setTextViewText(R.id.c_main, main)
                    setViewVisibility(R.id.c_sub, if (sub == null) View.GONE else View.VISIBLE)
                    setTextViewText(R.id.c_sub, sub ?: "")
                } else {
                    setTextViewText(R.id.c_main, highLow(main, sub))
                }
                setViewVisibility(R.id.c_rain, if (rain == null) View.GONE else View.VISIBLE)
                setTextViewText(R.id.c_rain, rain ?: "")
            }

        private fun fillHours(
            c: Context, v: RemoteViews, target: Int, w: Weather, s: Settings, count: Int, small: Boolean, rain: Boolean,
        ) {
            v.removeAllViews(target)
            w.nextHours(count).forEachIndexed { i, h ->
                val label = if (i == 0) "Jetzt" else "%02d".format(h.time.hour)
                v.addView(target, column(c, small, label, iconOf(h.code, h.isDay), s.temp(h.temp), null, if (rain) "${h.rainProb} %" else null))
            }
        }

        private fun fillDays(
            c: Context, v: RemoteViews, target: Int, days: List<Day>, w: Weather, s: Settings,
            small: Boolean, rain: Boolean, sub: Boolean,
        ) {
            v.removeAllViews(target)
            val today = w.localNow().toLocalDate()
            days.forEach { d ->
                val main = if (sub) s.temp(d.max) else "${s.temp(d.max)}/${s.temp(d.min)}"
                v.addView(
                    target,
                    column(
                        c, small, dayName(d.date, today), iconOf(d.code, true), main,
                        if (sub) s.temp(d.min) else null, if (rain) "${d.rainProb} %" else null,
                    ),
                )
            }
        }
    }
}
