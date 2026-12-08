package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.data.external.ExternalSearchUiState
import com.example.data.external.ExternalTrack
import com.example.data.external.SearchSource
import com.example.data.local.UserDownloadPreferences
import com.example.model.AudioFormatOption
import com.example.model.DownloadConfig
import com.example.model.DownloadMode
import com.example.model.MediaItem
import com.example.model.QualityOption
import com.example.model.VideoFormatOption
import com.example.model.formatDuration
import com.example.player.PlayerTrack
import com.example.ui.components.ExpressiveFormatMenuOverlay
import com.example.ui.theme.LiquidDropTheme
import com.example.ui.viewmodel.MainViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

// ¿Parece un enlace de Spotify/Deezer? El texto compartido puede
// traer el enlace con palabras alrededor ("escucha esto ..."), así
// que se busca el primer token con el host y se le quitan los
// signos de puntuación de los bordes. Sin esquema se le pone
// https://. Mismo criterio que usa la búsqueda (SearchScreen.kt);
// el parseo estricto (host + tipo + id) lo hace el backend.
internal fun extractExternalLinkUrl(text: String): String? {
    for (rawToken in text.split(Regex("\\s+"))) {
        val token = rawToken.trim()
            .trimStart('<', '(', '[', '"', '\'')
            .trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '>', '"', '\'')
        if (token.contains("open.spotify.com", ignoreCase = true) ||
            token.contains("deezer.com", ignoreCase = true)
        ) {
            if (token.startsWith("http://", ignoreCase = true) ||
                token.startsWith("https://", ignoreCase = true)
            ) {
                return token
            }
            return "https://$token"
        }
    }
    return null
}

sealed class ShareOverlayState {
    data class Loading(val url: String) : ShareOverlayState()
    data class Ready(val media: MediaItem) : ShareOverlayState()
    data class Error(val url: String?, val message: String) : ShareOverlayState()
}

class ShareOverlayActivity : ComponentActivity() {

    private var sharedUrlState = mutableStateOf<String?>(null)

    // Descargas externas (v1.12.0): downloadExternalTrack espera
    // hasta que la descarga termina; el overlay se cierra al
    // confirmar, así que la espera NO puede vivir en el scope de la
    // actividad (se cancelaría la descarga). Este scope vive lo que
    // el proceso, como el de MainActivity.
    private val externalShareDownloadScope =
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // ViewModel solo para enlaces externos: resolveExternalLink y
    // downloadExternalTrack viven en MainViewModel. Se crea
    // perezoso: en los enlaces de YouTube nunca se instancia.
    private val externalViewModel: MainViewModel by viewModels {
        MainViewModel.Factory((application as LiquidDropApp).container)
    }

    // MainViewModel.init registra el relleno de autoplay en el
    // PlayerManager COMPARTIDO (onQueueRunningLow/onPlaybackEnded).
    // Si el overlay creara su ViewModel sin más, al cerrarse el
    // overlay el relleno del reproductor principal quedaría
    // apuntando a un ViewModel muerto y el autoplay dejaría de
    // rellenar la cola. Por eso se guardan los callbacks previos
    // justo antes de crear el ViewModel del overlay y se restauran
    // al salir, solo si siguen siendo los del overlay.
    private var prevQueueLow: ((PlayerTrack) -> Unit)? = null
    private var prevPlaybackEnded: (() -> Unit)? = null
    private var overlayQueueLow: ((PlayerTrack) -> Unit)? = null
    private var overlayPlaybackEnded: (() -> Unit)? = null
    private var externalVmCallbacksSaved = false

    private fun resolveExternalViewModel(): MainViewModel {
        val container = (application as LiquidDropApp).container
        if (!externalVmCallbacksSaved) {
            externalVmCallbacksSaved = true
            prevQueueLow = container.playerManager.onQueueRunningLow
            prevPlaybackEnded = container.playerManager.onPlaybackEnded
        }
        val vm = externalViewModel
        overlayQueueLow = container.playerManager.onQueueRunningLow
        overlayPlaybackEnded = container.playerManager.onPlaybackEnded
        return vm
    }

    override fun onDestroy() {
        val playerManager = (application as LiquidDropApp).container.playerManager
        if (playerManager.onQueueRunningLow == overlayQueueLow) {
            playerManager.onQueueRunningLow = prevQueueLow
        }
        if (playerManager.onPlaybackEnded == overlayPlaybackEnded) {
            playerManager.onPlaybackEnded = prevPlaybackEnded
        }
        super.onDestroy()
    }

    // Descarga una rola externa (v1.12.0): el overlay se cierra en
    // cuanto se confirma (como en YouTube) y el resultado llega por
    // Toast, porque la espera vive en el scope del proceso.
    private fun startExternalDownload(
        viewModel: MainViewModel,
        track: ExternalTrack,
        mode: DownloadMode,
        videoFormat: VideoFormatOption,
        audioFormat: AudioFormatOption,
        selectedQuality: QualityOption
    ) {
        Toast.makeText(
            applicationContext,
            "Buscando el audio en YouTube Music…",
            Toast.LENGTH_SHORT
        ).show()
        externalShareDownloadScope.launch {
            var announced = false
            val result = viewModel.downloadExternalTrack(
                track, mode, videoFormat, audioFormat, selectedQuality
            ) { _, _, _ ->
                if (!announced) {
                    announced = true
                    Toast.makeText(
                        applicationContext,
                        "Descarga iniciada: ${track.title}",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            result.fold(
                onSuccess = {
                    Toast.makeText(
                        applicationContext,
                        "Descarga terminada: ${track.title}",
                        Toast.LENGTH_SHORT
                    ).show()
                },
                onFailure = { error ->
                    Toast.makeText(
                        applicationContext,
                        error.message ?: "Falló la descarga",
                        Toast.LENGTH_LONG
                    ).show()
                }
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )
        sharedUrlState.value = extractUrlFromIntent(intent)

        val container = (application as LiquidDropApp).container

        setContent {
            LiquidDropTheme {
                val targetUrl = sharedUrlState.value
                ShareOverlayScreen(
                    targetUrl = targetUrl,
                    container = container,
                    getExternalViewModel = ::resolveExternalViewModel,
                    onStartExternalDownload = ::startExternalDownload,
                    onClose = { finish() },
                    onDownloadEnqueued = {
                        Toast.makeText(
                            this@ShareOverlayActivity,
                            getString(R.string.download_started_toast),
                            Toast.LENGTH_SHORT
                        ).show()
                        finish()
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        sharedUrlState.value = extractUrlFromIntent(intent)
    }

    private fun extractUrlFromIntent(intent: Intent?): String? {
        if (intent == null) return null
        val container = (application as LiquidDropApp).container
        val rawCandidate = when (intent.action) {
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            Intent.ACTION_VIEW -> intent.dataString
            else -> intent.getStringExtra(Intent.EXTRA_TEXT) ?: intent.dataString
        }
        // Enlace externo (v1.12.0): se saca el token de Spotify/Deezer
        // del texto compartido antes que el de YouTube.
        extractExternalLinkUrl(rawCandidate.orEmpty())?.let { return it }
        return container.youtubeDlRepository.extractYoutubeUrl(rawCandidate)
            ?: rawCandidate?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
    }
}

@Composable
private fun ShareOverlayScreen(
    targetUrl: String?,
    container: AppContainer,
    getExternalViewModel: () -> MainViewModel,
    onStartExternalDownload: (MainViewModel, ExternalTrack, DownloadMode, VideoFormatOption, AudioFormatOption, QualityOption) -> Unit,
    onClose: () -> Unit,
    onDownloadEnqueued: () -> Unit
) {
    val userPrefs by container.preferencesRepository.preferencesFlow
        .collectAsStateWithLifecycle(initialValue = UserDownloadPreferences())

    // Enlace externo (v1.12.0): se resuelve con el ViewModel
    // externo y se muestran sus rolas para descargar; lo demás
    // sigue el flujo de YouTube de siempre.
    if (targetUrl != null && extractExternalLinkUrl(targetUrl) != null) {
        ExternalShareContent(
            targetUrl = targetUrl,
            container = container,
            viewModel = getExternalViewModel(),
            onStartExternalDownload = onStartExternalDownload,
            onClose = onClose
        )
        return
    }

    var overlayState by remember(targetUrl) {
        mutableStateOf<ShareOverlayState>(
            if (targetUrl.isNullOrBlank()) {
                ShareOverlayState.Error(
                    url = null,
                    message = "No se encontró un enlace de YouTube válido en el texto compartido."
                )
            } else {
                ShareOverlayState.Loading(targetUrl)
            }
        )
    }

    var retryNonce by remember { mutableIntStateOf(0) }

    LaunchedEffect(targetUrl, retryNonce) {
        if (!targetUrl.isNullOrBlank()) {
            overlayState = ShareOverlayState.Loading(targetUrl)
            val result = container.youtubeDlRepository.fetchVideoDetails(targetUrl)
            overlayState = result.fold(
                onSuccess = { media -> ShareOverlayState.Ready(media) },
                onFailure = { err ->
                    ShareOverlayState.Error(
                        url = targetUrl,
                        message = err.message ?: "No se pudieron obtener los formatos con yt-dlp."
                    )
                }
            )
        }
    }

    var pendingConfig by remember { mutableStateOf<DownloadConfig?>(null) }
    val context = LocalContext.current

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        pendingConfig?.let { cfg ->
            container.downloadManager.enqueueDownload(cfg)
            pendingConfig = null
            onDownloadEnqueued()
        }
    }

    fun dispatchDownload(config: DownloadConfig) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingConfig = config
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            container.downloadManager.enqueueDownload(config)
            onDownloadEnqueued()
        }
    }

    when (val state = overlayState) {
        is ShareOverlayState.Ready -> {
            ExpressiveFormatMenuOverlay(
                media = state.media,
                isLoadingMetadata = false,
                initialPreferences = userPrefs,
                onDismiss = onClose,
                onDownloadConfirmed = ::dispatchDownload
            )
        }

        is ShareOverlayState.Loading -> {
            ShareLoadingSheet(
                url = state.url,
                title = stringResource(R.string.fetching_video_info),
                onClose = onClose
            )
        }

        is ShareOverlayState.Error -> {
            ShareErrorSheet(
                title = "No se pudo abrir el video",
                message = state.message,
                url = state.url,
                onRetry = { retryNonce++ },
                onClose = onClose
            )
        }
    }
}

// Hoja de carga del overlay (YouTube y enlaces externos): mismo
// diseño que antes tenía el when de ShareOverlayState, extraído
// para reutilizarlo en el flujo externo.
@Composable
private fun ShareLoadingSheet(
    url: String,
    title: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClose
            ),
        contentAlignment = Alignment.BottomCenter
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 560.dp)
                .navigationBarsPadding()
                .padding(12.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
                .testTag("share_overlay_loading")
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(38.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Link,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    FilledTonalIconButton(onClick = onClose) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.label_cancel)
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(26.dp),
                        strokeWidth = 2.8.dp
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = url,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

// Hoja de error del overlay (YouTube y enlaces externos): mismo
// diseño que antes tenía el when de ShareOverlayState, extraído
// para reutilizarlo en el flujo externo.
@Composable
private fun ShareErrorSheet(
    title: String,
    message: String,
    url: String?,
    onRetry: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClose
            ),
        contentAlignment = Alignment.BottomCenter
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 560.dp)
                .navigationBarsPadding()
                .padding(12.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
                .testTag("share_overlay_error")
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(26.dp)
                        )
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    FilledTonalIconButton(onClick = onClose) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.label_cancel)
                        )
                    }
                }

                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (!url.isNullOrBlank()) {
                    Button(
                        onClick = onRetry,
                        shape = RoundedCornerShape(18.dp),
                        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.label_retry))
                    }
                }
            }
        }
    }
}

// Descarga externa pendiente de permiso (v1.12.0): guarda la
// elección completa del menú (modo, formato y calidad) para
// reanudarla cuando se concede POST_NOTIFICATIONS.
private data class PendingExternalDownload(
    val track: ExternalTrack,
    val mode: DownloadMode,
    val videoFormat: VideoFormatOption,
    val audioFormat: AudioFormatOption,
    val selectedQuality: QualityOption
)

// Enlace compartido de Spotify/Deezer (v1.12.0): se resuelve con
// resolveExternalLink y se muestran sus rolas para descargar. Rola
// suelta -> 1 fila; álbum/playlist/artista -> su lista. El menú de
// descarga es el mismo ExpressiveFormatMenuOverlay de YouTube; al
// confirmar, el overlay se cierra y la descarga corre en el scope
// del proceso (ver startExternalDownload).
@Composable
private fun ExternalShareContent(
    targetUrl: String,
    container: AppContainer,
    viewModel: MainViewModel,
    onStartExternalDownload: (MainViewModel, ExternalTrack, DownloadMode, VideoFormatOption, AudioFormatOption, QualityOption) -> Unit,
    onClose: () -> Unit
) {
    val userPrefs by container.preferencesRepository.preferencesFlow
        .collectAsStateWithLifecycle(initialValue = UserDownloadPreferences())
    val extState by viewModel.externalSearchState.collectAsStateWithLifecycle()

    var retryNonce by remember { mutableIntStateOf(0) }

    LaunchedEffect(targetUrl, retryNonce) {
        viewModel.resolveExternalLink(targetUrl)
    }

    var trackForMenu by remember { mutableStateOf<ExternalTrack?>(null) }
    var pendingDownload by remember { mutableStateOf<PendingExternalDownload?>(null) }
    val context = LocalContext.current

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        pendingDownload?.let { pending ->
            pendingDownload = null
            onStartExternalDownload(
                viewModel, pending.track, pending.mode, pending.videoFormat,
                pending.audioFormat, pending.selectedQuality
            )
            onClose()
        }
    }

    // Igual que dispatchDownload en el flujo de YouTube: sin el
    // permiso de notificaciones no se encola hasta concederlo.
    fun confirmExternalDownload(
        track: ExternalTrack,
        mode: DownloadMode,
        videoFormat: VideoFormatOption,
        audioFormat: AudioFormatOption,
        selectedQuality: QualityOption
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingDownload = PendingExternalDownload(
                track, mode, videoFormat, audioFormat, selectedQuality
            )
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            onStartExternalDownload(
                viewModel, track, mode, videoFormat, audioFormat, selectedQuality
            )
            onClose()
        }
    }

    when (val state = extState) {
        ExternalSearchUiState.Idle,
        ExternalSearchUiState.Loading -> {
            ShareLoadingSheet(
                url = targetUrl,
                title = "Abriendo el enlace…",
                onClose = onClose
            )
        }

        is ExternalSearchUiState.Ready -> {
            if (state.tracks.isEmpty()) {
                ShareErrorSheet(
                    title = "No se pudo abrir el enlace",
                    message = "Ese enlace no trae rolas.",
                    url = targetUrl,
                    onRetry = { retryNonce++ },
                    onClose = onClose
                )
            } else {
                ExternalTrackListSheet(
                    tracks = state.tracks,
                    title = state.title,
                    source = state.source,
                    onClose = onClose,
                    onTrackClick = { trackForMenu = it }
                )
                trackForMenu?.let { track ->
                    ExpressiveFormatMenuOverlay(
                        media = track.toMediaItem(),
                        isLoadingMetadata = false,
                        initialPreferences = userPrefs,
                        onDismiss = { trackForMenu = null },
                        onDownloadConfirmed = { config ->
                            trackForMenu = null
                            confirmExternalDownload(
                                track, config.mode, config.videoFormat,
                                config.audioFormat, config.selectedQuality
                            )
                        }
                    )
                }
            }
        }

        is ExternalSearchUiState.Error -> {
            ShareErrorSheet(
                title = "No se pudo abrir el enlace",
                message = state.message,
                url = targetUrl,
                onRetry = { retryNonce++ },
                onClose = onClose
            )
        }

        ExternalSearchUiState.NeedsSpotifyCredentials -> {
            ShareErrorSheet(
                title = "No se pudo abrir el enlace",
                message = "Faltan las credenciales de Spotify: pon tu " +
                    "Client ID y Client Secret en Ajustes.",
                url = targetUrl,
                onRetry = { retryNonce++ },
                onClose = onClose
            )
        }
    }
}

// Lista de rolas de un enlace externo (v1.12.0): misma hoja
// inferior que las demás del overlay (radio 28dp, ancho máx
// 560dp), con portada, título, artista y duración por rola. Picarle
// a una rola abre su menú de descarga.
@Composable
private fun ExternalTrackListSheet(
    tracks: List<ExternalTrack>,
    title: String?,
    source: SearchSource,
    onClose: () -> Unit,
    onTrackClick: (ExternalTrack) -> Unit,
    modifier: Modifier = Modifier
) {
    val sourceName = if (source == SearchSource.SPOTIFY) "Spotify" else "Deezer"
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClose
            ),
        contentAlignment = Alignment.BottomCenter
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 560.dp)
                .navigationBarsPadding()
                .padding(12.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
                .testTag("share_overlay_external_list")
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(38.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Link,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    FilledTonalIconButton(onClick = onClose) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.label_cancel)
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = title ?: sourceName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "$sourceName • ${tracks.size} " +
                            if (tracks.size == 1) "rola" else "rolas",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                LazyColumn(
                    modifier = Modifier.heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(tracks, key = { "${it.source}_${it.id}" }) { track ->
                        ExternalShareTrackRow(
                            track = track,
                            onClick = { onTrackClick(track) }
                        )
                    }
                }
            }
        }
    }
}

// Fila de rola externa en el overlay (v1.12.0): portada 48dp,
// título, artista • duración y botón de descarga.
@Composable
private fun ExternalShareTrackRow(
    track: ExternalTrack,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
        ) {
            AsyncImage(
                model = track.coverUrl,
                contentDescription = track.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val subtitle = buildString {
                val artists = track.artists.joinToString(", ")
                if (artists.isNotBlank()) append(artists)
                if (track.durationSeconds > 0) {
                    if (isNotEmpty()) append(" • ")
                    append(formatDuration(track.durationSeconds))
                }
            }
            Text(
                text = subtitle.ifBlank { "Artista desconocido" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = onClick, modifier = Modifier.size(40.dp)) {
            Icon(
                imageVector = Icons.Rounded.Download,
                contentDescription = stringResource(R.string.label_download_now),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

// Una rola externa como MediaItem, solo para pintarla en el menú de
// descarga existente (igual que en SearchScreen.kt). La descarga
// real no usa este MediaItem: el backend empareja la rola con
// YouTube Music y arma su propio DownloadConfig.
private fun ExternalTrack.toMediaItem(): MediaItem = MediaItem(
    id = id,
    title = title,
    channel = artists.joinToString(", "),
    durationSeconds = durationSeconds,
    thumbnailUrl = coverUrl,
    webpageUrl = sourceUrl
)
