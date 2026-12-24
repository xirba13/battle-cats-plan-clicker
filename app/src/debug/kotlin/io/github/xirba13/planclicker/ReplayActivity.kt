package io.github.xirba13.planclicker

import android.app.Activity
import android.graphics.Color
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast

/**
 * Plays a recording of the game in place of the game, to try the watching without spending tickets: `replay.mp4` (or
 * .webm) in this app's external files, showing only the game's screen. It waits on its first picture, and every touch
 * makes it go on or pause. Keep it to a few Mbit/s, or an emulator can't play it smoothly.
 */
class ReplayActivity : Activity(), SurfaceHolder.Callback {
    private val player = MediaPlayer()
    private lateinit var surface: SurfaceView

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= 28) window.attributes.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        surface = SurfaceView(this)
        val frame = FrameLayout(this)
        frame.setBackgroundColor(Color.rgb(120, 70, 30))
        frame.addView(surface, FrameLayout.LayoutParams(1, 1, Gravity.CENTER))
        // As tall as the screen, like the game.
        frame.addOnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
            val height = bottom - top
            val width = height * 16 / 9
            if (surface.layoutParams.height != height && right - left >= width) frame.post { surface.layoutParams = FrameLayout.LayoutParams(width, height, Gravity.CENTER) }
        }
        setContentView(frame)
        surface.holder.addCallback(this)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.hide(WindowInsets.Type.systemBars())
            window.insetsController?.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        val folder = getExternalFilesDir(null)
        val video = folder?.listFiles().orEmpty().find { it.nameWithoutExtension == "replay" }
        if (video == null) {
            Toast.makeText(this, "Put the recording here: $folder/replay.mp4", Toast.LENGTH_LONG).show()
            return finish()
        }
        player.reset()
        player.setDataSource(video.path)
        player.setDisplay(holder)
        player.setOnPreparedListener { it.seekTo(0) }
        player.setOnInfoListener { _, what, extra -> Log.i("Replay", "info $what $extra at ${player.currentPosition} ms").let { true } }
        player.setOnCompletionListener {
            // With many frames dropped, the replay says nothing about the watching.
            val count = it.metrics
            Log.i("Replay", "over, dropped ${count.getLong(MediaPlayer.MetricsConstants.FRAMES_DROPPED)} of ${count.getLong(MediaPlayer.MetricsConstants.FRAMES)} frames")
        }
        player.prepareAsync()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action != MotionEvent.ACTION_DOWN) return true
        Log.i("Replay", "touched at ${event.rawX.toInt()}, ${event.rawY.toInt()} at ${player.currentPosition} ms")
        if (player.isPlaying) player.pause() else player.start()
        return true
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit

    override fun surfaceDestroyed(holder: SurfaceHolder) = player.reset()

    override fun onDestroy() {
        super.onDestroy()
        player.release()
    }
}
