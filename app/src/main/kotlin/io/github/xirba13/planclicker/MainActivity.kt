package io.github.xirba13.planclicker

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.Settings
import android.security.advancedprotection.AdvancedProtectionManager
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.xirba13.planclicker.PlanStore.Trouble
import io.github.xirba13.planclicker.core.Mode
import io.github.xirba13.planclicker.core.Plan
import io.github.xirba13.planclicker.core.PlanException
import io.github.xirba13.planclicker.core.Ticket
import io.github.xirba13.planclicker.databinding.ActivityMainBinding
import java.io.IOException

/** Opens a plan, shows how far it got and starts the [WatchService], once everything it needs is allowed. */
class MainActivity : AppCompatActivity() {
    private lateinit var views: ActivityMainBinding
    private lateinit var store: PlanStore

    private val pickFile = registerForActivityResult(OpenInDownloads()) { it?.let(::open) }
    private val allowOverlay = registerForActivityResult(StartActivityForResult()) { if (Settings.canDrawOverlays(this)) start() }
    private val allowTaps = registerForActivityResult(StartActivityForResult()) {
        // Android needs a moment to start the service.
        views.root.postDelayed({ if (TapService.current != null) start() else explainTapsOff() }, 500)
    }
    private val allowNotification = registerForActivityResult(RequestPermission()) { askForCapture() }
    private val allowCapture = registerForActivityResult(StartActivityForResult()) { result ->
        val consent = result.data
        if (result.resultCode != RESULT_OK || consent == null) {
            Toast.makeText(this, R.string.capture_refused, Toast.LENGTH_LONG).show()
        } else {
            ContextCompat.startForegroundService(this, WatchService.intent(this, result.resultCode, consent))
            Watcher.GAMES.firstNotNullOfOrNull(packageManager::getLaunchIntentForPackage)?.let(::startActivity)
                ?: Toast.makeText(this, R.string.game_not_found, Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        enableEdgeToEdge()
        views = ActivityMainBinding.inflate(layoutInflater)
        setContentView(views.root)
        ViewCompat.setOnApplyWindowInsetsListener(views.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.updatePadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        store = PlanStore(this)
        views.openPlan.setOnClickListener { pickFile.launch(arrayOf("application/json", "text/*", "application/octet-stream")) }
        views.goToSite.setOnClickListener { browse(getString(R.string.site)) }
        views.openSite.setOnClickListener { store.plan()?.linkAfter(store.done)?.let(::browse) }
        views.copyLink.setOnClickListener { store.plan()?.linkAfter(store.done)?.let { WatchService.copy(this, it) } }
        views.startOver.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setMessage(R.string.start_over_question)
                .setPositiveButton(R.string.start_over) { _, _ -> store.startOver(); show() }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
        views.oneByOne.setOnClickListener { use(Mode.ONE_BY_ONE) }
        views.tenByTen.setOnClickListener {
            if (store.mode != Mode.TEN_BY_TEN) MaterialAlertDialogBuilder(this)
                .setMessage(R.string.ten_by_ten_question)
                .setPositiveButton(R.string.ten_by_ten_use) { _, _ -> use(Mode.TEN_BY_TEN) }
                .setNegativeButton(R.string.cancel, null)
                .setOnDismissListener { show() }
                .show()
        }
        views.tenExchanged.setOnClickListener { use(Mode.TEN_EXCHANGED) }
        views.tap.setOnClickListener { start(taps = true) }
        views.watch.setOnClickListener { start(taps = false) }
        views.stop.setOnClickListener { startService(WatchService.stopIntent(this)) }
        if (state == null) intent.data?.let(::open)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.data?.let(::open)
    }

    override fun onStart() {
        super.onStart()
        // How the last run ended is also said here, so its card would only be in the way.
        if (!WatchService.running) stopService(Intent(this, WatchService::class.java))
        WatchService.onChange = ::show
        show()
    }

    override fun onStop() {
        super.onStop()
        WatchService.onChange = null
    }

    private fun open(file: Uri) {
        if (WatchService.running) return complain(getString(R.string.stop_first))
        try {
            val text = contentResolver.openInputStream(file)?.use { it.readBytes().decodeToString() } ?: throw IOException()
            store.use(text)
        } catch (e: PlanException) {
            complain(e.message!!)
        } catch (e: IOException) {
            complain(getString(R.string.plan_unreadable))
        } catch (e: SecurityException) {
            complain(getString(R.string.plan_unreadable))
        }
        show()
    }

    private fun browse(link: String) = try {
        startActivity(Intent(Intent.ACTION_VIEW, link.toUri()))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(this, link, Toast.LENGTH_LONG).show()
    }

    private fun complain(message: String) {
        MaterialAlertDialogBuilder(this).setMessage(message).setPositiveButton(android.R.string.ok, null).show()
    }

    private fun show() {
        val plan = store.plan()
        val done = store.done
        views.planText.text = plan?.let { describe(it, done) } ?: getString(R.string.no_plan)
        views.goToSite.isVisible = plan == null
        views.progress.isVisible = plan != null
        views.buttons.isVisible = plan != null
        if (plan == null) return
        val next = plan.draws.getOrNull(done)
        views.progressText.text = listOf(
            getString(R.string.done_of, done, plan.draws.size),
            next?.let { getString(R.string.next_draw, it.item.name, it.banner.label, it.pos) } ?: getString(R.string.all_done),
        ).joinToString("\n")
        views.progressBar.max = plan.draws.size
        views.progressBar.progress = done
        val isBroken = store.trouble == Trouble.WRONG
        val outcome = listOfNotNull(store.outcome, getString(R.string.plan_broken).takeIf { isBroken })
        views.outcome.isVisible = outcome.isNotEmpty()
        views.outcome.text = outcome.joinToString("\n")
        showMode(plan, done)
        views.startOver.isVisible = (done > 0 || store.open > 0 || store.trouble != Trouble.NONE) && !WatchService.running
        views.openSite.isVisible = plan.link.isNotEmpty()
        views.copyLink.isVisible = plan.link.isNotEmpty()
        views.stop.isVisible = WatchService.running
        for (button in listOf(views.tap, views.watch)) {
            button.isVisible = !WatchService.running
            button.isEnabled = next != null && !isBroken
        }
    }

    private fun use(mode: Mode) {
        store.mode = mode
        show()
    }

    private fun showMode(plan: Plan, done: Int) {
        val (choice, advice) = when (store.mode) {
            Mode.ONE_BY_ONE -> R.id.one_by_one to R.string.before_one_by_one
            Mode.TEN_BY_TEN -> R.id.ten_by_ten to R.string.before_ten_by_ten
            Mode.TEN_EXCHANGED -> R.id.ten_exchanged to R.string.before_ten_exchanged
        }
        views.mode.check(choice)
        for (button in listOf(views.oneByOne, views.tenByTen, views.tenExchanged)) button.isEnabled = !WatchService.running
        val tens = plan.tensAfter(done)
        views.tens.isVisible = store.mode.makesTens && done < plan.draws.size
        views.tens.text = if (tens == 0) getString(R.string.no_tens) else getString(R.string.tens, tens, plan.draws.size - done - tens * Plan.TEN)
        views.beforeText.text = getString(R.string.before_text, getString(advice))
    }

    private fun describe(plan: Plan, done: Int): String {
        val left = plan.draws.drop(done)
        val tickets = Ticket.entries.associateWith { t -> left.count { it.banner.ticket == t } }.filterValues { it > 0 }
        val wanted = plan.draws.filter { it.target }.groupingBy { it.item.name }.eachCount()
        val unknown = left.filter { !store.knows(it.item.id, it.banner) }.map { it.item.name }.distinct()
        return listOfNotNull(
            resources.getQuantityString(R.plurals.draws, plan.draws.size, plan.draws.size),
            wanted.map { (name, n) -> if (n > 1) "$n × $name" else name }.takeIf { it.isNotEmpty() }?.let { getString(R.string.wanted, it.joinToString()) },
            tickets.map { (kind, n) -> "$n ${kind.label}" }.takeIf { it.isNotEmpty() }?.let { getString(R.string.tickets_needed, it.joinToString()) },
            unknown.takeIf { it.isNotEmpty() }?.let { getString(R.string.will_ask, it.joinToString()) },
        ).joinToString("\n")
    }

    private fun start(taps: Boolean) {
        store.taps = taps
        start()
    }

    /** Settles what is still open from the last run, asks for each permission that is missing, and then starts. */
    private fun start() {
        val plan = store.plan() ?: return
        when {
            // The app can go on with prizes that are still in the game. But not while it watches somebody draw one by one.
            store.trouble == Trouble.UNSEEN || !store.taps && store.mode == Mode.ONE_BY_ONE && store.open > 0 -> askAboutLastDraws(plan)
            !Settings.canDrawOverlays(this) -> explain(R.string.overlay_needed, R.string.allow) {
                allowOverlay.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.fromParts("package", packageName, null)))
            }
            store.taps && TapService.current == null -> explain(R.string.taps_needed, R.string.allow) {
                allowTaps.launch(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
            Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED ->
                allowNotification.launch(Manifest.permission.POST_NOTIFICATIONS) // works without it too
            else -> askForCapture()
        }
    }

    /** To go on, the app has to know whether those draws were made. If they were and nobody says so, it would make them again. */
    private fun askAboutLastDraws(plan: Plan) {
        val draws = plan.draws.drop(store.done).take(store.open)
        val question = layoutInflater.inflate(R.layout.question, null) as TextView
        val answers = if (draws.size == 1) {
            val draw = draws[0]
            question.text = getString(R.string.last_draw_question, store.done + 1, draw.item.name, draw.banner.label)
            arrayOf(getString(R.string.last_draw_made, draw.item.name), getString(R.string.last_draw_wrong), getString(R.string.last_draw_not_made))
        } else {
            question.text = getString(R.string.last_draws_question, store.done + 1, store.done + draws.size, draws.joinToString { it.item.name })
            arrayOf(getString(R.string.last_draws_made), getString(R.string.last_draws_wrong), getString(R.string.last_draws_not_made))
        }
        MaterialAlertDialogBuilder(this)
            .setCustomTitle(question)
            .setItems(answers) { _, answer ->
                if (answer != 1) store.settle(plan, areMade = answer == 0)
                // After a wrong answer the question comes again with the next start.
                store.outcome = if (answer == 1) getString(R.string.plan_broken) else null
                show()
                if (answer != 1 && store.done < plan.draws.size) start()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun explainTapsOff() {
        val isBlocked = Build.VERSION.SDK_INT >= 36 && getSystemService(AdvancedProtectionManager::class.java)?.isAdvancedProtectionEnabled == true
        if (isBlocked) complain(getString(R.string.taps_blocked)) else explain(R.string.taps_off, R.string.app_info) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        }
    }

    private fun explain(message: Int, button: Int, onOk: () -> Unit) {
        MaterialAlertDialogBuilder(this).setMessage(message).setPositiveButton(button) { _, _ -> onOk() }.setNegativeButton(R.string.cancel, null).show()
    }

    private fun askForCapture() {
        val manager = getSystemService(MediaProjectionManager::class.java)
        // A single app's window could have another size than the screen, and taps go by the screen.
        allowCapture.launch(
            if (Build.VERSION.SDK_INT >= 34) manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay()) else manager.createScreenCaptureIntent(),
        )
    }

    /** Browsers put the plan there. Without a folder, Android shows recent files, and in MuMu that list stays empty. */
    private class OpenInDownloads : OpenDocument() {
        override fun createIntent(context: Context, input: Array<String>): Intent = super.createIntent(context, input).putExtra(
            DocumentsContract.EXTRA_INITIAL_URI,
            DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Download"),
        )
    }
}
