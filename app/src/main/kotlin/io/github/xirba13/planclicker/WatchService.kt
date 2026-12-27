package io.github.xirba13.planclicker

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.widget.Toast
import androidx.core.app.ServiceCompat
import androidx.core.app.NotificationCompat
import androidx.core.content.IntentCompat
import io.github.xirba13.planclicker.core.Plan
import io.github.xirba13.planclicker.core.Target
import io.github.xirba13.planclicker.core.numbers

/** Keeps the [Watcher] running while the user is in the game, and puts what it says over the game. */
class WatchService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val store by lazy { PlanStore(this) }
    private lateinit var plan: Plan
    private var taps = false
    private var overlay: Overlay? = null
    private var watcher: Watcher? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            if (running) watcher?.stop(getString(R.string.stopped_by_you)) else stopSelf()
            return START_NOT_STICKY
        }
        if (!running) taps = store.taps
        // Android wants the service in the foreground before it may use the user's consent.
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0
        ServiceCompat.startForeground(this, NOTIFICATION, notification(), type)
        if (!running) {
            overlay?.close() // the last run's end can still be on screen
            if (!start(intent)) stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun start(intent: Intent?): Boolean {
        val consent = intent?.let { IntentCompat.getParcelableExtra(it, CONSENT, Intent::class.java) } ?: return false
        plan = store.plan() ?: return false
        val projection = getSystemService(MediaProjectionManager::class.java).getMediaProjection(intent.getIntExtra(RESULT, 0), consent) ?: return false
        projection.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                watcher?.stop(getString(R.string.capture_ended))
            }
        }, main)
        store.outcome = null
        overlay = Overlay(this, staysOn = taps) { watcher?.stop(getString(R.string.stopped_by_you)) }
        watcher = Watcher(this, projection, plan, store, taps) { status -> main.post { show(status) } }.also { it.start() }
        running = true
        return true
    }

    private fun show(status: Status) {
        val overlay = overlay ?: return
        when (status) {
            is Status.Watching -> {
                val draw = status.draw
                val due = status.due
                overlay.say(
                    when {
                        status.emptying -> getString(if (taps) R.string.emptying else R.string.empty_it)
                        status.checked -> getString(R.string.draw_checked, status.number, plan.draws.size, draw.item.name)
                        else -> getString(R.string.draw_status, status.number, plan.draws.size, draw.item.name, draw.banner.label)
                    },
                    when {
                        due?.target == Target.TAB -> getString(if (taps) R.string.tapping_tab else R.string.tap_tab, draw.banner.label)
                        due != null -> getString(if (taps) R.string.tapping_target else R.string.tap_target, due.target.label)
                        status.arriving -> getString(R.string.where)
                        status.lost -> getString(R.string.unknown_screen)
                        else -> getString(R.string.wait)
                    },
                )
                if (!taps) overlay.pointAt(due)
            }
            is Status.Question -> overlay.ask(
                getString(R.string.question, status.expected.name), status.picture?.toBitmap(), R.string.yes, R.string.no,
            ) { watcher?.answer(it) }
            is Status.Missed -> {
                val names = status.places.joinToString { plan.draws[it].item.name }
                val question = resources.getQuantityString(R.plurals.missed, status.places.size, numbers(status.places), names)
                val hint = getString(R.string.missed_hint).takeIf { !store.mode.exchanges } // what was exchanged isn't there
                overlay.ask(listOfNotNull(question, hint).joinToString("\n\n"), null, R.string.yes, R.string.no) { watcher?.answer(it) }
            }
            is Status.Ended -> {
                val open = status.unchecked
                val message = listOfNotNull(
                    status.message ?: getString(R.string.finished),
                    getString(R.string.done_of, store.done, plan.draws.size).takeIf { status.message != null },
                    when {
                        open > 0 && !status.wrong -> resources.getQuantityString(if (status.unconfirmed) R.plurals.not_checked else R.plurals.maybe_not_checked, open, open)
                        status.unconfirmed -> maxOf(1, open).let { resources.getQuantityString(R.plurals.not_counted, it, it) }
                        status.inDoubt -> getString(R.string.maybe_not_counted)
                        else -> null
                    },
                ).joinToString("\n")
                store.outcome = message
                running = false
                getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification(message))
                val link = plan.linkAfter(store.done)
                // Without a draw, or after one I couldn't confirm, the link doesn't hold the seed the game is at now.
                val copyLabel = if (store.done > 0 && !status.unconfirmed && !status.inDoubt) R.string.copy_new_seed_link else R.string.copy_link
                overlay.ask(message, null, R.string.close, if (link != null) copyLabel else null) { close ->
                    if (!close) copy(this, link!!)
                    stopSelf()
                }
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        overlay?.followRotation()
    }

    override fun onDestroy() {
        running = false
        overlay?.close()
        watcher?.stop(getString(R.string.stopped_by_you))
    }

    /** With the stop button, or when the run is over, with its [outcome]. */
    private fun notification(outcome: String? = null): Notification {
        val channel = NotificationChannel(CHANNEL, getString(R.string.channel), NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        val stop = PendingIntent.getService(this, 0, Intent(this, WatchService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_watching).setContentIntent(open).setOngoing(true)
        if (outcome == null) {
            notification.setContentTitle(getString(if (taps) R.string.tapping else R.string.watching)).addAction(0, getString(R.string.stop), stop)
        } else {
            notification.setContentTitle(getString(R.string.app_name)).setContentText(outcome).setStyle(NotificationCompat.BigTextStyle().bigText(outcome))
        }
        return notification.build()
    }

    companion object {
        private const val STOP = "stop"
        private const val RESULT = "result"
        private const val CONSENT = "consent"
        private const val CHANNEL = "watching"
        private const val NOTIFICATION = 1

        /** Hears when a run begins or ends. */
        var onChange: (() -> Unit)? = null

        var running = false
            private set(value) {
                field = value
                onChange?.invoke()
            }

        /** To start a run with the user's consent for screen capture. */
        fun intent(context: Context, result: Int, consent: Intent): Intent =
            Intent(context, WatchService::class.java).putExtra(RESULT, result).putExtra(CONSENT, consent)

        fun stopIntent(context: Context): Intent = Intent(context, WatchService::class.java).setAction(STOP)

        fun copy(context: Context, link: String) {
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(link, link))
            // Newer versions of Android say it themselves.
            if (Build.VERSION.SDK_INT < 33) Toast.makeText(context, R.string.link_copied, Toast.LENGTH_SHORT).show()
        }
    }
}
