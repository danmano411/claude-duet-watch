package app.duetwatch.scores

import android.app.Activity
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.samsung.android.sdk.health.data.HealthDataService
import com.samsung.android.sdk.health.data.error.ErrorCode
import com.samsung.android.sdk.health.data.error.HealthDataException
import com.samsung.android.sdk.health.data.error.ResolvablePlatformException
import com.samsung.android.sdk.health.data.permission.AccessType
import com.samsung.android.sdk.health.data.permission.Permission
import com.samsung.android.sdk.health.data.request.DataType.EnergyScoreType
import com.samsung.android.sdk.health.data.request.DataType.SleepType
import com.samsung.android.sdk.health.data.request.DataTypes
import com.samsung.android.sdk.health.data.request.InstantTimeFilter
import com.samsung.android.sdk.health.data.request.LocalDateFilter
import com.samsung.android.sdk.health.data.request.Ordering
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

private const val READ_MILLIS = 10_000L
private val SLEEP = Permission.of(DataTypes.SLEEP, AccessType.READ)
private val ENERGY = Permission.of(DataTypes.ENERGY_SCORE, AccessType.READ)
private val BOTH = setOf(SLEEP, ENERGY)

/** A score from 0 to 100, and the day it is for. */
private data class Score(val value: Int, val day: LocalDate)

private data class Scores(val sleep: Score?, val energy: Score?)

/** The newest of each from the last two days. With only one of them allowed, that one; with none, Samsung Health's error. */
private suspend fun read(context: Context): Scores = withTimeout(READ_MILLIS) {
    val store = HealthDataService.getStore(context.applicationContext)
    val granted = store.getGrantedPermissions(BOTH)
    val now = Instant.now()
    val sleep = if (SLEEP !in granted && ENERGY in granted) null else store.readData(
        DataTypes.SLEEP.readDataRequestBuilder
            .setInstantTimeFilter(InstantTimeFilter.of(now - Duration.ofDays(2), now)).setOrdering(Ordering.DESC).build(),
    ).dataList.firstNotNullOfOrNull { night ->
        night.getValue(SleepType.SLEEP_SCORE)?.let { Score(it, (night.endTime ?: night.startTime).atZone(ZoneId.systemDefault()).toLocalDate()) }
    }
    val today = LocalDate.now()
    val energy = if (ENERGY !in granted) null else listOf(today, today.minusDays(1)).firstNotNullOfOrNull { day ->
        store.readData(DataTypes.ENERGY_SCORE.readDataRequestBuilder.setLocalDateFilter(LocalDateFilter.of(day, day.plusDays(1))).build())
            .dataList.firstNotNullOfOrNull { it.getValue(EnergyScoreType.ENERGY_SCORE) }?.let { Score(it.roundToInt(), day) }
    }
    Scores(sleep, energy)
}

/** One row: the two scores and their days, or null for what there is not. No row if Samsung Health refuses. */
class ScoresProvider : ContentProvider() {
    override fun onCreate() = true

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): Cursor {
        val rows = MatrixCursor(arrayOf("sleep", "sleepDay", "energy", "energyDay"))
        try {
            val s = runBlocking { read(context!!) }
            rows.addRow(arrayOf<Any?>(s.sleep?.value, s.sleep?.day?.toEpochDay(), s.energy?.value, s.energy?.day?.toEpochDay()))
        } catch (e: Exception) {
            Log.w("DuetScores", "not read: ${e.javaClass.simpleName}")
        }
        return rows
    }

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?) = 0
}

/** Asks Samsung Health for access, and shows whether it works. */
class MainActivity : Activity() {
    private val scope = MainScope()
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (24 * resources.displayMetrics.density).toInt()
        status = TextView(this).apply { textSize = 18f; setPadding(0, 0, 0, pad) }
        val allow = Button(this).apply {
            text = "Allow in Samsung Health"
            setOnClickListener { scope.launch { show { HealthDataService.getStore(applicationContext).requestPermissions(BOTH, this@MainActivity) } } }
        }
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad); addView(status); addView(allow) }
        setContentView(LinearLayout(this).apply { fitsSystemWindows = true; addView(column) })
    }

    override fun onResume() {
        super.onResume()
        scope.launch { show() }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun show(first: (suspend () -> Unit)? = null) {
        status.text = try {
            first?.invoke()
            val s = withContext(Dispatchers.IO) { read(this@MainActivity) }
            "Sleep score: ${s.sleep?.value ?: "none yet"}\nEnergy score: ${s.energy?.value ?: "none yet"}\n\nDuet Watch passes these to your watch."
        } catch (e: ResolvablePlatformException) {
            if (first != null && e.hasResolution) e.resolve(this) // only on the button, or going back would open it again
            "Samsung Health needs your attention first. Tap the button."
        } catch (e: HealthDataException) {
            when (e.errorCode) {
                ErrorCode.ERR_ACCESS_CONTROL -> "Turn on Developer Mode for Data Read in Samsung Health: Settings, About Samsung Health, tap the version 10 times."
                ErrorCode.ERR_NO_USER_PERMISSION -> "Samsung Health has not allowed this app to read your scores yet."
                else -> "Samsung Health error ${e.errorCode}."
            }
        } catch (e: TimeoutCancellationException) {
            "Samsung Health did not answer. Open it once, then come back."
        }
    }
}
