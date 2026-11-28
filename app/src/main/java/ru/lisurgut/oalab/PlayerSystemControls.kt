package ru.lisurgut.oalab

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.os.Build
import android.os.PowerManager
import android.util.Rational
import android.view.View
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import java.util.UUID
import kotlin.math.roundToInt

internal class PlayerSystemControls(private val activity: MainActivity) {
    private var player: Player? = null
    private var library: LocalLibrary? = null
    private var view: PlayerView? = null
    private var seek: ((Long) -> Unit)? = null
    private var action: String? = null
    private var stopped = false
    private var resumeOnStart = false
    private var appliedParams: PipState? = null
    private val supported
        get() = activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            updatePictureInPicture()
        }
    }
    private val viewLayout = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        updatePictureInPicture()
    }
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) {
                resumeOnStart = false
                if (library?.playbackOption(PlaybackOption.PauseLocked) == true) player?.pause()
            } else if (intent.action == action && activity.isInPictureInPictureMode) {
                val current = player ?: return
                val step = (library?.seekSeconds ?: 10) * 1_000L
                when (intent.getIntExtra("command", -1)) {
                    0 -> seek?.invoke(-step)
                    1 -> {
                        if (current.playbackState == Player.STATE_ENDED) {
                            current.seekToDefaultPosition(0)
                            current.play()
                        } else if (current.playWhenReady) current.pause() else current.play()
                    }
                    2 -> seek?.invoke(step)
                }
            }
        }
    }

    fun attach(player: Player, library: LocalLibrary, seek: (Long) -> Unit) {
        val token = activity.packageName + ".PIP." + UUID.randomUUID()
        action = token
        this.player = player
        this.library = library
        this.seek = seek
        ContextCompat.registerReceiver(activity, receiver, IntentFilter(token).apply {
            addAction(Intent.ACTION_SCREEN_OFF)
        }, ContextCompat.RECEIVER_NOT_EXPORTED)
        player.addListener(listener)
        updatePictureInPicture()
    }

    fun detach(player: Player) {
        if (this.player !== player) return
        player.removeListener(listener)
        view?.removeOnLayoutChangeListener(viewLayout)
        activity.unregisterReceiver(receiver)
        this.player = null
        library = null
        view = null
        seek = null
        action = null
        resumeOnStart = false
        updatePictureInPicture()
    }

    fun setPlayerView(value: PlayerView) {
        if (view === value) return
        view?.removeOnLayoutChangeListener(viewLayout)
        view = value
        value.addOnLayoutChangeListener(viewLayout)
        updatePictureInPicture()
    }

    fun onStart() {
        stopped = false
        if (resumeOnStart && library?.playbackOption(PlaybackOption.ResumeForeground) == true &&
            activity.getSystemService(PowerManager::class.java)?.isInteractive == true
        ) player?.play()
        resumeOnStart = false
    }

    fun onStop() {
        stopped = true
        if (!activity.isInPictureInPictureMode) pauseInBackground()
    }

    fun onPictureInPictureChanged(active: Boolean) {
        if (!active && stopped) pauseInBackground()
        updatePictureInPicture()
    }

    private fun pauseInBackground() {
        val current = player ?: return
        if (library?.playbackOption(PlaybackOption.PauseBackground) == true && current.playWhenReady) {
            resumeOnStart = library?.playbackOption(PlaybackOption.ResumeForeground) == true
            current.pause()
        }
    }

    fun enterAutomaticallyOnLegacyAndroid() {
        if (Build.VERSION.SDK_INT < 31 && automatic()) enterPictureInPicture()
    }

    fun enterPictureInPicture(): Boolean {
        if (player == null || library?.enablePip != true || !supported) return false
        return try {
            activity.enterPictureInPictureMode(parameters())
        } catch (_: IllegalStateException) {
            false
        }
    }

    fun updatePictureInPicture() {
        if (!supported) return
        val state = pipState()
        if (state == appliedParams) return
        try {
            activity.setPictureInPictureParams(parameters(state))
            appliedParams = state
        } catch (_: IllegalStateException) { }
    }

    private data class PipState(
        val action: String?,
        val autoEnter: Boolean,
        val playing: Boolean,
        val seconds: Int,
        val ratio: Rational,
        val source: Rect?
    )

    private fun pipState() = PipState(
        action = action.takeIf { library?.enablePip == true },
        autoEnter = automatic(),
        playing = player?.playWhenReady == true && player?.playbackState != Player.STATE_ENDED,
        seconds = library?.seekSeconds ?: 10,
        ratio = aspectRatio(),
        source = sourceRect()
    )

    private fun automatic(): Boolean = library?.enablePip == true &&
        library?.playbackOption(PlaybackOption.AutoPip) == true && player?.playWhenReady == true &&
        player?.playbackState != Player.STATE_ENDED

    private fun aspectRatio(): Rational {
        val size = player?.videoSize
        if (size == null || size.width <= 0 || size.height <= 0) return Rational(16, 9)
        val ratio = (size.width * size.pixelWidthHeightRatio / size.height).coerceIn(.42f, 2.38f)
        return Rational((ratio * 1_000).roundToInt(), 1_000)
    }

    private fun sourceRect(): Rect? {
        val target = view?.videoSurfaceView ?: view ?: return null
        val rect = Rect()
        return rect.takeIf { target.getGlobalVisibleRect(it) && !it.isEmpty }
    }

    private fun parameters(state: PipState = pipState()): PictureInPictureParams {
        val builder = PictureInPictureParams.Builder().setAspectRatio(state.ratio)
        state.source?.let { builder.setSourceRectHint(it) }
        if (Build.VERSION.SDK_INT >= 31) {
            builder.setAutoEnterEnabled(state.autoEnter).setSeamlessResizeEnabled(true)
        }
        val actions = state.action?.let { token ->
            val seconds = state.seconds
            listOf(
                remoteAction(token, 0, R.drawable.ic_pip_seek_back, "Назад на $seconds с"),
                remoteAction(token, 1,
                    if (state.playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                    if (state.playing) "Пауза" else "Воспроизвести"),
                remoteAction(token, 2, R.drawable.ic_pip_seek_forward, "Вперёд на $seconds с")
            ).take(activity.maxNumPictureInPictureActions)
        }.orEmpty()
        return builder.setActions(actions).build()
    }

    private fun remoteAction(token: String, command: Int, icon: Int, label: String): RemoteAction {
        val intent = Intent(token).setPackage(activity.packageName).putExtra("command", command)
        val pending = PendingIntent.getBroadcast(activity, command, intent, PendingIntent.FLAG_IMMUTABLE)
        return RemoteAction(Icon.createWithResource(activity, icon), label, label, pending)
    }
}
