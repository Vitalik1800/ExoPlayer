package com.vs18.exoplayer

import android.app.*
import android.content.pm.*
import android.content.res.*
import android.os.*
import android.support.v4.media.session.*
import android.util.Log
import android.util.Rational
import android.widget.*
import androidx.activity.*
import androidx.annotation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.*
import androidx.core.view.*
import androidx.lifecycle.*
import androidx.lifecycle.viewmodel.compose.*
import androidx.navigation.*
import androidx.navigation.compose.*
import com.google.android.exoplayer2.*
import com.google.android.exoplayer2.database.*
import com.google.android.exoplayer2.ext.mediasession.*
import com.google.android.exoplayer2.source.hls.*
import com.google.android.exoplayer2.text.*
import com.google.android.exoplayer2.trackselection.*
import com.google.android.exoplayer2.ui.*
import com.google.android.exoplayer2.upstream.*
import com.google.android.exoplayer2.upstream.cache.*
import com.vs18.exoplayer.databinding.*
import java.io.*

class MainActivity : ComponentActivity() {

    lateinit var player: ExoPlayer
    private lateinit var binding: ActivityMainBinding
    private var cache: SimpleCache? = null
    private lateinit var mediaSession: MediaSessionCompat
    private lateinit var mediaSessionConnector: MediaSessionConnector

    @RequiresApi(Build.VERSION_CODES.O)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        try {
            val cacheDir = File(cacheDir, "media")
            val evictor = LeastRecentlyUsedCacheEvictor(100L*1024*1024)
            val dbProvider = StandaloneDatabaseProvider(this)
            cache = SimpleCache(cacheDir, evictor, dbProvider)
        } catch (e: Exception) {
            Log.w("ExoPlayer", "Cache init failed: ${e.message}")
            cache =  null
        }

        val httpFactory = DefaultHttpDataSource.Factory()
        val cacheDataSourceFactory = CacheDataSource.Factory()
            .setCache(cache!!)
            .setUpstreamDataSourceFactory(httpFactory)
            .setCacheWriteDataSinkFactory(null)

        val trackSelector = DefaultTrackSelector(this).apply {
            setParameters(buildUponParameters()
                .setPreferredTextLanguage("eng")
                .setRendererDisabled(C.TRACK_TYPE_TEXT, false)
            )
        }

        player = ExoPlayer.Builder(this)
            .setTrackSelector(trackSelector)
            .build()

        mediaSession = MediaSessionCompat(this, "ExoPlayerSession")
        mediaSessionConnector = MediaSessionConnector(mediaSession)
        mediaSessionConnector.setPlayer(player)

        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                Log.e("ExoPlayer", "Playback error: ${error.message}", error)
                Toast.makeText(this@MainActivity, "Playback error: ${error.message}", Toast.LENGTH_LONG).show()
            }

            override fun onCues(cueGroup: CueGroup) {
                Log.d("ExoPlayer", "onCues: count=${cueGroup.cues.size}")
                cueGroup.cues.forEach { cue ->
                    Log.d("ExoPlayer", "Cue text: ${cue.text}")
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                Log.d("ExoPlayer", "Tracks changed: ${tracks.groups.size}")
                tracks.groups.forEachIndexed { i, group ->
                    Log.d("ExoPlayer", "Group[$i]: type=${group.type}, adaptive=${group.isAdaptiveSupported}")
                }
                val subtitleTracks = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
                Log.d("ExoPlayer", "Subtitle tracks count: ${subtitleTracks.size}")
                if (subtitleTracks.isNotEmpty()) {
                    Toast.makeText(this@MainActivity, "Subtitles available: ${subtitleTracks.size}", Toast.LENGTH_LONG).show()
                }
            }
        })

        val mediaItem = MediaItem.Builder()
            .setUri("http://sample.vodobox.com/planete_interdite/planete_interdite_alternate.m3u8")
            .setDrmConfiguration(
                MediaItem.DrmConfiguration.Builder(C.WIDEVINE_UUID)
                    .setLicenseUri("https://proxy.uat.widevine.com/proxy?provider=widevine&video_id=f08e80da-bf1d-4e3d-8899-f0f6155f6efa")
                    .build()
            )
            .build()

        val mediaSource = HlsMediaSource.Factory(cacheDataSourceFactory).createMediaSource(mediaItem)
        player.setMediaSource(mediaSource)
        player.prepare()
        player.playWhenReady = true

        binding.playerComposeView.setContent {
            MaterialTheme {
                PlayerScreen(player)
            }
        }

        binding.composeView.setContent {
            MaterialTheme {
                Navigation()
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .build()
            enterPictureInPictureMode(params)
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        binding.playerComposeView.isVisible = !isInPictureInPictureMode
        if (!isInPictureInPictureMode) {
            binding.composeView.isVisible = false
        } else {
            binding.composeView.isVisible = true
        }
    }

    override fun onStart() {
        super.onStart()
        if (::player.isInitialized) player.playWhenReady = true
    }

    override fun onStop() {
        super.onStop()
        if (::player.isInitialized) player.playWhenReady = false
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::player.isInitialized) player.release()
        cache?.release()
        mediaSession.release()
    }
}

@Composable
fun PlayerScreen(player: ExoPlayer) {
    var isPlaying by remember { mutableStateOf(player.isPlaying) }
    var playbackPosition by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }

    LaunchedEffect(player) {
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isNowPlaying: Boolean) {
                isPlaying = isNowPlaying
            }

            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                playbackPosition = player.currentPosition
                duration = player.duration
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    duration = player.duration
                }
                playbackPosition = player.currentPosition
            }
        })
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(200.dp)
            .background(Color.Black),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AndroidView (
            factory = { context ->
                PlayerView(context).apply {
                    this.player = player
                    useController = false
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(180.dp)
        )
        Row (
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = {
                    if (isPlaying) {
                        player.pause()
                    } else {
                        player.play()
                    }
                }
            ) {
                Icon (
                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (isPlaying) "Pause" else "Play",
                    tint = Color.White
                )
            }
            LinearProgressIndicator(
                progress = { if (duration > 0) (playbackPosition.toFloat() / duration).coerceIn(0f, 1f) else 0f},
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp),
                color = Color.White,
                trackColor = Color.Gray
            )
        }
    }
}

@Composable
fun Navigation() {
    val navController = rememberNavController()
    NavHost(navController = navController, startDestination = "todo") {
        composable("todo") { TodoScreen(navController) }
        composable("player") { PlayerScreen(navController)}
    }
}

@Composable
fun TodoScreen(navController: NavHostController) {
    val viewModel: TodoViewModel = viewModel()
    val tasks = viewModel.tasks
    var taskText by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        OutlinedTextField(
            value = taskText,
            onValueChange = { taskText = it},
            label = { Text("New Task") },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
           Button(
               onClick = {
                   if (taskText.isNotBlank()) {
                       viewModel.addTask(taskText)
                       taskText = ""
                   }
               }
           ) {
               Text("Add Task")
           }
            Button(
                onClick = { navController.navigate("player") }
            ) {
                Text("Go to Player")
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        LazyColumn {
            items(tasks) { task ->
                Text (
                    text = task,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
fun PlayerScreen(navController: NavHostController) {
    val context = LocalContext.current
    val player = (context as? MainActivity)?.player ?: return

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = true
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(200.dp)
        )
        Button(
            onClick = { navController.popBackStack() },
            modifier = Modifier.padding(16.dp)
        ) {
            Text("Back to Todo")
        }
    }
}

class TodoViewModel : ViewModel() {
    private val _tasks = mutableStateListOf<String>()
    val tasks: SnapshotStateList<String> = _tasks

    fun addTask (task: String) {
        _tasks.add(task)
    }
}