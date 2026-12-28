package io.github.matguitarist.kamiro.ui

import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import android.os.ParcelFileDescriptor
import io.github.matguitarist.kamiro.data.OpenedFile
import io.github.matguitarist.kamiro.server.ServerPath
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleStartEffect
import io.github.matguitarist.androidlib.log.AppLog
import io.github.matguitarist.kamiro.KamiroApp
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.model.Facts
import io.github.matguitarist.kamiro.model.FileItem
import java.io.IOException
import kotlinx.coroutines.delay

/** Plays one video with Android's own player. Music from another app stops meanwhile. For the main thread. */
@Stable
class Player(private val context: Context, private val path: String, private val startsAtOnce: Boolean) {
    private val media = MediaPlayer()
    private val sound = context.getSystemService(AudioManager::class.java)
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
        .setOnAudioFocusChangeListener { if (it < 0) pause() }
        .build()
    /** Headphones pulled out: the room doesn't need to hear the rest. */
    private val unplugged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = pause()
    }

    var isReady by mutableStateOf(false)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var isSeeking by mutableStateOf(false)
        private set
    var hasFailed by mutableStateOf(false)
        private set
    /** The first image is on screen: the thumbnail can go. */
    var isShown by mutableStateOf(false)
        private set
    /** Width over height, once known. */
    var aspect by mutableFloatStateOf(0f)
        private set
    var position by mutableIntStateOf(0)
        private set
    var length by mutableIntStateOf(0)
        private set
    private var busy = false
    private var wanted = -1
    @Volatile private var released = false
    /** A server's file, open for as long as it plays. */
    private var far: ParcelFileDescriptor? = null

    init {
        media.setAudioAttributes(focus.audioAttributes)
        media.setOnPreparedListener {
            length = it.duration.coerceAtLeast(0)
            isReady = true
            if (startsAtOnce) play() else it.seekTo(0)
        }
        media.setOnVideoSizeChangedListener { _, width, height -> if (width > 0 && height > 0) aspect = width.toFloat() / height }
        media.setOnInfoListener { _, what, _ ->
            if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) isShown = true
            false
        }
        media.setOnCompletionListener {
            isPlaying = false
            position = length
            sound.abandonAudioFocusRequest(focus)
        }
        media.setOnSeekCompleteListener {
            // Only the last place asked for counts: seeking to each one would lag behind the finger.
            val next = wanted
            wanted = -1
            if (next >= 0) go(next) else busy = false
        }
        media.setOnErrorListener { _, what, extra ->
            AppLog.w("Preview", "The video can't be played: $what, $extra")
            hasFailed = true
            isPlaying = false
            true
        }
        ContextCompat.registerReceiver(context, unplugged, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED)
        if (!ServerPath.isOne(path)) start { media.setDataSource(path) }
        else CoroutineScope(Dispatchers.Main).launch {
            // Not cut short: whoever opens a file closes it.
            val file = withContext(NonCancellable + Dispatchers.IO) { runCatching { OpenedFile.read(path) }.getOrNull().also { if (released) it?.close() } }
            if (released) return@launch
            far = file
            start { media.setDataSource((file ?: throw IOException("No answer")).fileDescriptor) }
        }
    }

    private fun start(open: () -> Unit) {
        try {
            open()
            media.prepareAsync()
        } catch (error: IOException) {
            AppLog.w("Preview", "The video can't be read", error)
            hasFailed = true
        }
    }

    fun showOn(surface: Surface?) {
        if (!released) media.setSurface(surface)
    }

    fun play() {
        if (!isReady || hasFailed || released) return
        if (sound.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
        media.start()
        isPlaying = true
    }

    fun pause() {
        if (!isPlaying || released) return
        media.pause()
        isPlaying = false
        sound.abandonAudioFocusRequest(focus)
    }

    fun toggle() = if (isPlaying) pause() else play()

    fun seek(to: Int) {
        if (!isReady || released) return
        isSeeking = true
        position = to
        if (busy) wanted = to else go(to)
    }

    fun doneSeeking() { isSeeking = false }

    private fun go(to: Int) {
        busy = true
        media.seekTo(to.toLong(), MediaPlayer.SEEK_CLOSEST)
    }

    fun tick() {
        if (isPlaying && !isSeeking && !busy && !released) position = media.currentPosition
    }

    fun release() {
        if (released) return
        released = true
        isPlaying = false
        context.unregisterReceiver(unplugged)
        sound.abandonAudioFocusRequest(focus)
        media.release()
        // Its goodbye goes over the network.
        far?.let { file -> CoroutineScope(Dispatchers.IO).launch { runCatching { file.close() } } }
    }
}

/** [starts] when it's the one that was tapped; a video that's swiped to waits for its button. */
@Composable
fun VideoPage(item: FileItem, state: PreviewState, current: Boolean, starts: Boolean, onClose: () -> Unit, onOpenElsewhere: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val thumbnails = (context.applicationContext as KamiroApp).thumbnails
    val small = remember(item) { thumbnails.known(item, big = true) }
    var player by remember(item) { mutableStateOf<Player?>(null) }
    // Only the video on screen has a player: phones have few decoders.
    DisposableEffect(item, current) {
        val mine = if (current) Player(context.applicationContext, item.path, starts) else null
        player = mine
        if (mine != null) state.player = mine
        onDispose {
            mine?.release()
            if (state.player === mine) state.player = null
        }
    }
    LifecycleStartEffect(player) { onStopOrDispose { player?.pause() } }
    val now = player
    LaunchedEffect(now?.isPlaying) {
        while (now?.isPlaying == true) {
            now.tick()
            delay(100)
        }
    }
    val aspect = now?.aspect?.takeIf { it > 0 } ?: small?.let { it.width.toFloat() / it.height } ?: (16f / 9)
    LaunchedEffect(aspect) { state.aspects[item.path] = aspect }

    Box(
        Modifier.fillMaxSize().previewTouch(state.flight, scope, null, onClose) { state.bars = !state.bars }
            .semantics { contentDescription = item.name }.testTag("preview-video"),
        Alignment.Center,
    ) {
        if (now?.hasFailed == true) {
            CantShow(R.string.video_failed, onOpenElsewhere)
            return@Box
        }
        Box(Modifier.aspectRatio(aspect), Alignment.Center) {
            if (now != null) Screen(now)
            if (now?.isShown != true && small != null) Image(small, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        }
        if (now != null && now.isReady && !now.isPlaying && state.bars && state.flight.isAtRest) {
            FilledIconButton(
                now::play,
                Modifier.size(72.dp).testTag("play-big"),
                colors = IconButtonDefaults.filledIconButtonColors(Color.Black.copy(alpha = 0.55f), Color.White),
            ) { Icon(Icons.Filled.PlayArrow, stringResource(R.string.play), Modifier.size(40.dp)) }
        }
    }
}

@Composable
private fun Screen(player: Player) {
    AndroidView({ context ->
        TextureView(context).apply {
            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                private var surface: Surface? = null
                override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                    surface = Surface(texture).also(player::showOn)
                }
                override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit
                override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
                override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                    player.showOn(null)
                    surface?.release()
                    return true
                }
            }
        }
    }, Modifier.fillMaxSize()) { it.keepScreenOn = player.isPlaying }
}

/** Play, where it is, and how long it is. */
@Composable
fun PlayerBar(player: Player) {
    if (!player.isReady || player.hasFailed) return
    val text = MaterialTheme.typography.labelMedium
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(player::toggle, Modifier.testTag("play")) {
            Icon(
                if (player.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                stringResource(if (player.isPlaying) R.string.pause else R.string.play), tint = Color.White,
            )
        }
        Text(Facts.duration(player.position.toLong()), Modifier.testTag("position"), Color.White, style = text)
        val spoken = stringResource(R.string.position_in_video)
        Slider(
            player.position.toFloat(), { player.seek(it.toInt()) },
            Modifier.weight(1f).padding(horizontal = 12.dp).semantics { contentDescription = spoken }.testTag("seek"),
            onValueChangeFinished = player::doneSeeking, valueRange = 0f..player.length.coerceAtLeast(1).toFloat(),
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Color.White.copy(alpha = 0.35f)),
        )
        Text(Facts.duration(player.length.toLong()), color = Color.White, style = text)
    }
}
