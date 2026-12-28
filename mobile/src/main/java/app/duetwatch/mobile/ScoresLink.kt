package app.duetwatch.mobile

import android.content.Context
import android.net.Uri
import android.util.Log
import app.duetwatch.shared.Protocol
import app.duetwatch.shared.Scores
import app.duetwatch.shared.scoreOf
import app.duetwatch.shared.toDataMap
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

/** Passes the sleep and energy score to the watch, if the app in scores/ is installed and may read them. */
object ScoresLink {
    private val SCORES = Uri.parse("content://app.duetwatch.scores")

    suspend fun pass(context: Context) {
        try {
            val scores = context.contentResolver.query(SCORES, null, null, null, null)?.use { row ->
                if (!row.moveToFirst()) return
                fun number(name: String) = row.getColumnIndexOrThrow(name).let { if (row.isNull(it)) null else row.getLong(it) }
                Scores(scoreOf(number("sleep")?.toInt(), number("sleepDay")), scoreOf(number("energy")?.toInt(), number("energyDay")))
            } ?: return
            // The watch hears of it only when something is new.
            val item = PutDataMapRequest.create(Protocol.PATH_SCORES).apply { dataMap.putAll(scores.toDataMap()) }
            Wearable.getDataClient(context).putDataItem(item.asPutDataRequest().setUrgent()).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("DuetScores", "not passed on: ${e.javaClass.simpleName}")
        }
    }
}
