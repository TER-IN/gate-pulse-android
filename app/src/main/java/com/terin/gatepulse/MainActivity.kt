package com.terin.gatepulse

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.lifecycle.lifecycleScope
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.terin.gatepulse.analysis.AnalysisSettings
import com.terin.gatepulse.analysis.friendlyLabel
import com.terin.gatepulse.analysis.secondsToTimecode
import com.terin.gatepulse.data.AnalysisEntity
import com.terin.gatepulse.data.AnalysisStatus
import com.terin.gatepulse.data.AppSettings
import com.terin.gatepulse.data.DateFormatPreference
import com.terin.gatepulse.data.EventEntity
import com.terin.gatepulse.data.Language
import com.terin.gatepulse.data.UiMode
import com.terin.gatepulse.worker.AnalysisWorker
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class MainActivity : ComponentActivity() {
    private val notificationPermissionLauncher = registerForActivityResult(RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { GatePulseApp() }
    }

    private fun displayName(uri: Uri): String {
        var name = uri.lastPathSegment ?: uri.toString()
        contentResolver.query(uri, null, null, null, null)?.use { cursor: Cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0 && cursor.moveToFirst()) name = cursor.getString(index)
        }
        return name
    }

    fun createAnalysis(uri: Uri) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        runCatching {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val id = UUID.randomUUID().toString()
        val app = application as GatePulseApplication
        val output = File(filesDir, "analyses/$id")
        lifecycleScope.launch {
            val defaults = AppSettings(this@MainActivity).state.first()
            val analysisSettings = AnalysisSettings(
                windowSec = defaults.windowSec,
                hopSec = defaults.hopSec,
                mergeGapSec = defaults.mergeGapSec,
                minEventSec = defaults.minEventSec,
                preRollSec = defaults.preRollSec,
                postRollSec = defaults.postRollSec,
                topN = defaults.topN,
                threshold = defaults.threshold,
            )
            val analysis = AnalysisEntity(
                id = id,
                createdAtMillis = System.currentTimeMillis(),
                sourceDisplayName = displayName(uri),
                sourceUri = uri.toString(),
                outputDirectory = output.absolutePath,
                settingsJson = analysisSettings.toJson(),
            )
            app.database.analysisDao().upsertAnalysis(analysis)
            WorkManager.getInstance(this@MainActivity).enqueue(
                OneTimeWorkRequestBuilder<AnalysisWorker>()
                    .setInputData(workDataOf(AnalysisWorker.KEY_ANALYSIS_ID to id))
                    .addTag(id)
                    .build(),
            )
        }
    }
}

@Composable
fun GatePulseApp() {
    val context = LocalContext.current
    val settingsStore = remember { AppSettings(context) }
    val settings by settingsStore.state.collectAsState(initial = com.terin.gatepulse.data.SettingsState())
    val localizedContext = remember(context, settings.language) { context.localized(settings.language) }
    val dark = when (settings.uiMode) {
        UiMode.DARK -> true
        UiMode.LIGHT -> false
        UiMode.SYSTEM -> androidx.compose.foundation.isSystemInDarkTheme()
    }
    CompositionLocalProvider(LocalContext provides localizedContext) {
        MaterialTheme(colorScheme = if (dark) androidx.compose.material3.darkColorScheme() else androidx.compose.material3.lightColorScheme()) {
            Surface(Modifier.fillMaxSize()) { GatePulseNav(settingsStore, settings.dateFormat) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GatePulseNav(settingsStore: AppSettings, dateFormat: DateFormatPreference) {
    val nav = rememberNavController()
    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.app_name)) }) },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(selected = false, onClick = { nav.navigate("home") }, icon = { Icon(Icons.Default.Home, null) }, label = { Text(stringResource(R.string.home)) })
                NavigationBarItem(selected = false, onClick = { nav.navigate("completed") }, icon = { Icon(Icons.AutoMirrored.Filled.List, null) }, label = { Text(stringResource(R.string.completed_analyses)) })
                NavigationBarItem(selected = false, onClick = { nav.navigate("settings") }, icon = { Icon(Icons.Default.Settings, null) }, label = { Text(stringResource(R.string.settings)) })
                NavigationBarItem(selected = false, onClick = { nav.navigate("about") }, icon = { Icon(Icons.Default.Info, null) }, label = { Text(stringResource(R.string.about)) })
            }
        },
    ) { padding ->
        NavHost(navController = nav, startDestination = "home", modifier = Modifier.padding(padding)) {
            composable("home") { HomeScreen(onCompleted = { nav.navigate("completed") }, onHelp = { nav.navigate("help") }) }
            composable("completed") { CompletedScreen(dateFormat, onOpen = { nav.navigate("report/$it") }) }
            composable("settings") { SettingsScreen(settingsStore) }
            composable("help") { InfoText(title = stringResource(R.string.help), body = stringResource(R.string.help_body)) }
            composable("about") { InfoText(title = stringResource(R.string.about), body = stringResource(R.string.about_body)) }
            composable("report/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) {
                ReportScreen(it.arguments?.getString("id").orEmpty(), dateFormat, onDeleted = { nav.navigate("completed") })
            }
        }
    }
}

@Composable
fun HomeScreen(onCompleted: () -> Unit, onHelp: () -> Unit) {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) context.findMainActivity()?.createAnalysis(uri)
    }
    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.offline_privacy), style = MaterialTheme.typography.bodyMedium)
        Button(onClick = { launcher.launch(arrayOf("audio/*")) }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.UploadFile, null)
            Text(stringResource(R.string.new_analysis), Modifier.padding(start = 8.dp))
        }
        Button(onClick = onCompleted, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.AutoMirrored.Filled.List, null)
            Text(stringResource(R.string.completed_analyses), Modifier.padding(start = 8.dp))
        }
        Button(onClick = onHelp, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Info, null)
            Text(stringResource(R.string.help), Modifier.padding(start = 8.dp))
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun CompletedScreen(dateFormat: DateFormatPreference, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val db = (context.applicationContext as GatePulseApplication).database
    val analyses by db.analysisDao().observeAnalyses().collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(analyses) { analysis ->
            Card(onClick = { onOpen(analysis.id) }, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text(formatDate(analysis.createdAtMillis, dateFormat), fontWeight = FontWeight.SemiBold)
                    Text(analysis.sourceDisplayName, style = MaterialTheme.typography.bodyMedium)
                    Text("${analysis.status} ${analysis.progressPercent}%", style = MaterialTheme.typography.labelMedium)
                    analysis.statusMessage?.let { Text(it, style = MaterialTheme.typography.labelMedium) }
                    if (analysis.status == AnalysisStatus.QUEUED || analysis.status == AnalysisStatus.RUNNING) {
                        LinearProgressIndicator(
                            progress = { analysis.progressPercent / 100f },
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        )
                    }
                    analysis.errorMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                        if (analysis.status == AnalysisStatus.QUEUED || analysis.status == AnalysisStatus.RUNNING) {
                            Button(onClick = {
                                scope.launch {
                                    WorkManager.getInstance(context).cancelAllWorkByTag(analysis.id)
                                    db.analysisDao().updateStatus(analysis.id, AnalysisStatus.CANCELLED, analysis.progressPercent, message = context.getString(R.string.cancelled))
                                }
                            }) {
                                Text(stringResource(R.string.cancel))
                            }
                        }
                        Button(onClick = {
                            scope.launch {
                                WorkManager.getInstance(context).cancelAllWorkByTag(analysis.id)
                                File(analysis.outputDirectory).deleteRecursively()
                                db.analysisDao().deleteAnalysis(analysis.id)
                            }
                        }) {
                            Text(stringResource(R.string.delete))
                        }
                    }
                }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun ReportScreen(id: String, dateFormat: DateFormatPreference, onDeleted: () -> Unit) {
    val context = LocalContext.current
    val db = (context.applicationContext as GatePulseApplication).database
    val analysis by db.analysisDao().observeAnalysis(id).collectAsState(initial = null)
    var sortByRank by remember { mutableStateOf(false) }
    val events by (if (sortByRank) db.eventDao().observeEventsByRank(id) else db.eventDao().observeEventsByTime(id)).collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    val player = remember { ExoPlayer.Builder(context).build() }
    var currentClip by remember { mutableStateOf<String?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0f) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                currentClip = mediaItem?.mediaId?.ifBlank { null }
                progress = 0f
            }

            override fun onIsPlayingChanged(value: Boolean) {
                isPlaying = value
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    currentClip = null
                    progress = 0f
                }
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    LaunchedEffect(player, currentClip, isPlaying) {
        while (currentClip != null) {
            val duration = player.duration.takeIf { it > 0L } ?: 0L
            progress = if (duration > 0L) (player.currentPosition.toFloat() / duration).coerceIn(0f, 1f) else 0f
            delay(250)
        }
    }
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text(stringResource(R.string.audio_activity_report), style = MaterialTheme.typography.headlineSmall)
            analysis?.let {
                Spacer(Modifier.height(8.dp))
                Text(it.sourceDisplayName)
                Text(formatDate(it.createdAtMillis, dateFormat))
                Text("${stringResource(R.string.duration)}: ${secondsToTimecode(it.sourceDurationSec)}")
                Text("${stringResource(R.string.events)}: ${it.totalEvents}")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !sortByRank, onClick = { sortByRank = false }, label = { Text(stringResource(R.string.sort_by_time)) })
                    FilterChip(selected = sortByRank, onClick = { sortByRank = true }, label = { Text(stringResource(R.string.sort_by_rank)) })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { playSequence(player, events) }) { Text(stringResource(R.string.play_all)) }
                    Button(onClick = { if (player.isPlaying) player.pause() else player.play() }) { Text(if (isPlaying) stringResource(R.string.pause) else stringResource(R.string.resume)) }
                    IconButton(onClick = {
                        scope.launch {
                            WorkManager.getInstance(context).cancelAllWorkByTag(it.id)
                            File(it.outputDirectory).deleteRecursively()
                            db.analysisDao().deleteAnalysis(it.id)
                            onDeleted()
                        }
                    }) { Icon(Icons.Default.Delete, stringResource(R.string.delete)) }
                }
            }
        }
        items(events) { event ->
            val isCurrent = currentClip == event.clipPath
            EventRow(
                event = event,
                isCurrent = isCurrent,
                isPlaying = isPlaying && isCurrent,
                progress = if (isCurrent) progress else 0f,
                onToggle = { toggleEventPlayback(player, event.clipPath) },
            )
        }
    }
}

@Composable
fun EventRow(event: EventEntity, isCurrent: Boolean, isPlaying: Boolean, progress: Float, onToggle: () -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        colors = if (isCurrent) {
            CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
        } else {
            CardDefaults.cardColors()
        },
    ) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconButton(onClick = onToggle) { Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, null) }
            Column(Modifier.weight(1f)) {
                Text("#${event.rank} ${secondsToTimecode(event.startSec)}", fontWeight = FontWeight.SemiBold)
                Text("${"%.1f".format(event.durationSec)}s - ${friendlyLabel(event.labelHint)}")
                if (isCurrent) {
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun SettingsScreen(settingsStore: AppSettings) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by settingsStore.state.collectAsState(initial = com.terin.gatepulse.data.SettingsState())
    var draft by remember(state) { mutableStateOf(state) }
    var savedMessage by remember { mutableStateOf<String?>(null) }
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { Text(stringResource(R.string.settings), style = MaterialTheme.typography.headlineSmall) }
        item { Text(stringResource(R.string.ui_mode)) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                UiMode.entries.forEach { mode -> FilterChip(selected = state.uiMode == mode, onClick = { scope.launch { settingsStore.setUiMode(mode) } }, label = { Text(mode.name.lowercase()) }) }
            }
        }
        item { Text(stringResource(R.string.language)) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Language.entries.forEach { lang -> FilterChip(selected = state.language == lang, onClick = { scope.launch { settingsStore.setLanguage(lang) } }, label = { Text(lang.name.lowercase()) }) }
            }
        }
        item { Text(stringResource(R.string.date_time_format)) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DateFormatPreference.entries.forEach { format -> FilterChip(selected = state.dateFormat == format, onClick = { scope.launch { settingsStore.setDateFormat(format) } }, label = { Text(if (format == DateFormatPreference.DMY) "DD/MM/YYYY H:S:I" else "YYYY/MM/DD H:S:I") }) }
            }
        }
        item { Text(stringResource(R.string.advanced_analysis)) }
        item { NumberRow(stringResource(R.string.window_sec), draft.windowSec) { draft = draft.copy(windowSec = it) } }
        item { NumberRow(stringResource(R.string.hop_sec), draft.hopSec) { draft = draft.copy(hopSec = it) } }
        item { NumberRow(stringResource(R.string.merge_gap_sec), draft.mergeGapSec) { draft = draft.copy(mergeGapSec = it) } }
        item { NumberRow(stringResource(R.string.min_event_sec), draft.minEventSec) { draft = draft.copy(minEventSec = it) } }
        item { NumberRow(stringResource(R.string.pre_roll_sec), draft.preRollSec) { draft = draft.copy(preRollSec = it) } }
        item { NumberRow(stringResource(R.string.post_roll_sec), draft.postRollSec) { draft = draft.copy(postRollSec = it) } }
        item { NumberRow(stringResource(R.string.top_n), draft.topN.toDouble()) { draft = draft.copy(topN = it.toInt().coerceAtLeast(1)) } }
        item { NumberRow(stringResource(R.string.threshold_auto), draft.threshold) { draft = draft.copy(threshold = it) } }
        item {
            Button(onClick = { scope.launch { settingsStore.setAnalysisDefaults(draft); savedMessage = context.getString(R.string.settings_saved) } }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.save))
            }
        }
        savedMessage?.let { item { Text(it, color = MaterialTheme.colorScheme.primary) } }
    }
}

@Composable
fun NumberRow(label: String, value: Double, onValue: (Double) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, modifier = Modifier.weight(1f))
        androidx.compose.material3.OutlinedTextField(
            value = if (value % 1.0 == 0.0) value.toInt().toString() else value.toString(),
            onValueChange = { text -> text.toDoubleOrNull()?.let(onValue) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
fun InfoText(title: String, body: String) {
    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, style = MaterialTheme.typography.headlineSmall)
        Text(body)
    }
}

fun toggleEventPlayback(player: ExoPlayer, path: String) {
    if (player.currentMediaItem?.mediaId == path) {
        if (player.isPlaying) player.pause() else player.play()
        return
    }
    player.setMediaItem(mediaItem(path))
    player.prepare()
    player.play()
}

fun playSequence(player: ExoPlayer, events: List<EventEntity>) {
    player.setMediaItems(events.map { mediaItem(it.clipPath) })
    player.prepare()
    player.play()
}

fun mediaItem(path: String): MediaItem =
    MediaItem.Builder()
        .setUri(Uri.fromFile(File(path)))
        .setMediaId(path)
        .build()

fun android.content.Context.localized(language: Language): android.content.Context {
    val locale = when (language) {
        Language.ENGLISH -> Locale.ENGLISH
        Language.VIETNAMESE -> Locale("vi")
    }
    Locale.setDefault(locale)
    val config = Configuration(resources.configuration)
    config.setLocale(locale)
    return LocalizedContextWrapper(this, createConfigurationContext(config))
}

private class LocalizedContextWrapper(
    base: Context,
    private val localized: Context,
) : ContextWrapper(base) {
    override fun getResources(): Resources = localized.resources
    override fun getAssets() = localized.assets
    override fun getTheme() = localized.theme
}

tailrec fun Context.findMainActivity(): MainActivity? = when (this) {
    is MainActivity -> this
    is ContextWrapper -> baseContext.findMainActivity()
    else -> null
}

fun formatDate(millis: Long, pref: DateFormatPreference): String {
    val pattern = if (pref == DateFormatPreference.DMY) "dd/MM/yyyy H:mm:ss" else "yyyy/MM/dd H:mm:ss"
    return SimpleDateFormat(pattern, Locale.getDefault()).format(Date(millis))
}
