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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

class RefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val c = applicationContext
        val places = (WeatherWidget.ids(c).map { Store.widgetPlace(c, it) } + Store.selected(c)).distinctBy { it.id }
        val ok = places.map { runCatching { Store.fetch(c, it) }.isSuccess }.all { it }
        WeatherWidget.updateAll(c)
        if (ok || runAttemptCount >= 3) Result.success() else Result.retry()
    }

    companion object {
        private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun schedule(c: Context) {
            val min = Store.settings(c).intervalMin.toLong()
            val work = PeriodicWorkRequestBuilder<RefreshWorker>(min, TimeUnit.MINUTES).setConstraints(online).build()
            WorkManager.getInstance(c).enqueueUniquePeriodicWork("refresh", ExistingPeriodicWorkPolicy.UPDATE, work)
        }

        fun runNow(c: Context) {
            val work = OneTimeWorkRequestBuilder<RefreshWorker>().setConstraints(online).build()
            WorkManager.getInstance(c).enqueueUniqueWork("refresh-now", ExistingWorkPolicy.KEEP, work)
        }
    }
}
