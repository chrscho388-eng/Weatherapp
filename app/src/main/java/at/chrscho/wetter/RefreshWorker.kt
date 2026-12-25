package at.chrscho.wetter

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

class RefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val c = applicationContext
        val shown = WeatherWidget.ids(c).map { Store.widgetPlace(c, it) }
        // Alle gespeicherten Orte, damit der Wechsel im Widget sofort und auch offline klappt.
        // Sofortabruf und Wiederholungen laden nur, was noch fehlt oder veraltet ist.
        val staleOnly = inputData.getBoolean(STALE_ONLY, false) || runAttemptCount > 0
        val places = (shown + Store.selected(c) + Store.widgetPlaces(c) + Store.places(c)).distinctBy { it.id }
            .filter { !staleOnly || Store.cached(c, it.id)?.isStale() != false }
        val errors = mutableListOf<Throwable>()
        for (p in places) {
            if (isStopped || Store.limitPause(c)) break
            runCatching { Store.fetch(c, p) }.exceptionOrNull()?.let { errors += it }
            if (shown.any { it.id == p.id }) WeatherWidget.updateAll(c)
        }
        WeatherWidget.updateAll(c)
        // Beim Abruflimit nicht wiederholen, sondern auf den nächsten regulären Abruf warten.
        val done = errors.isEmpty() || errors.any { it is NetException && it.limit }
        if (done || runAttemptCount >= 3) Result.success() else Result.retry()
    }

    companion object {
        private const val STALE_ONLY = "stale"
        private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun schedule(c: Context) {
            val min = Store.settings(c).intervalMin.toLong()
            val work = PeriodicWorkRequestBuilder<RefreshWorker>(min, TimeUnit.MINUTES).setConstraints(online).build()
            WorkManager.getInstance(c).enqueueUniquePeriodicWork("refresh", ExistingPeriodicWorkPolicy.UPDATE, work)
        }

        /** Lädt sofort alle Orte mit veralteten oder fehlenden Daten. */
        fun runNow(c: Context) {
            val work = OneTimeWorkRequestBuilder<RefreshWorker>().setConstraints(online)
                .setInputData(workDataOf(STALE_ONLY to true)).build()
            WorkManager.getInstance(c).enqueueUniqueWork("refresh-now", ExistingWorkPolicy.REPLACE, work)
        }
    }
}
