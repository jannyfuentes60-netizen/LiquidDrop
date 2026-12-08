package com.example.audio

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.MediaRouter2
import android.os.Build
import android.provider.Settings
import androidx.media3.cast.CastPlayer
import androidx.media3.cast.SessionAvailabilityListener
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.common.MediaMetadata
import com.example.player.PlayerTrack
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastOptions
import com.google.android.gms.cast.framework.OptionsProvider
import com.google.android.gms.cast.framework.SessionProvider
import com.google.android.gms.cast.framework.media.CastMediaOptions
import com.google.android.gms.cast.CastMediaControlIntent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

// Salida de audio (v1.12.0, Mornye §10: lib/widgets/audio_output_
// selector.dart, lib/services/audio_route_info.dart, cast/dlna/fcast).
// Prioridad: (1) teléfono/Bluetooth + etiqueta, (2) Cast (Cast SDK +
// media3-cast + servidor HTTP local), (3) DLNA, (4) FCast. Roku fuera
// (Mornye lo salta explícitamente). El tempo/pitch del reproductor
// NO se aplica al castear: el receptor suena normal.
//
// Lo que Mornye dice que NO se puede saber se muestra como
// "Unavailable" con su nota (ver LocalAudioInfo.kt): Android no
// reporta el códec Bluetooth negociado a las apps.

/** Dispositivo de salida descubierto en la red local. */
data class DiscoveredDevice(
    val id: String,
    val name: String,
    val kind: AudioRouteInfo.Kind,
    val address: String? = null,
    val port: Int? = null,
    val locationUrl: String? = null,
    /** URL de control AVTransport (DLNA) o null. */
    val controlUrl: String? = null
)

/** Dónde suena el audio ahora (Mornye: "Playing on …"). */
data class AudioRouteInfo(
    val label: String,
    val kind: Kind,
    val isCasting: Boolean = false
) {
    enum class Kind { PHONE, BLUETOOTH, CAST, DLNA, FCAST }

    /** Etiqueta bajo los controles del reproductor. En el teléfono
     * Mornye nunca muestra "Playing on Phone" (muestra el idle);
     * el usuario pidió que aquí sí se muestre. */
    val playingOnLabel: String get() = "Playing on $label"

    companion object {
        fun default() = AudioRouteInfo("Phone", Kind.PHONE)
    }
}

/** Destino remoto de audio (Cast / DLNA / FCast). El PlayerManager
 * lo usa en vez del ExoPlayer mientras isCasting == true. */
interface RemoteSink {
    val isCasting: Boolean
    fun load(url: String, track: PlayerTrack)
    fun play()
    fun pause()
    fun seekTo(positionMs: Long)
    fun stop()
    fun setVolume(volume: Float)
    val positionMs: Long
    val durationMs: Long
    val isPlaying: Boolean
}

// ---------------------------------------------------------------------
// Servidor HTTP local (Mornye §10.3): sirve los archivos locales a
// Cast/DLNA/FCast con soporte Range. Puerto efímero; la IP es la LAN
// del teléfono. Las URLs remotas de googlevideo se pasan directas al
// TV, sin pasar por aquí.
// ---------------------------------------------------------------------
class LocalMediaServer(private val context: Context) {
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private val tokens = ConcurrentHashMap<String, File>()

    val port: Int get() = serverSocket?.localPort ?: -1

    fun start(): Boolean {
        if (serverSocket != null) return true
        return try {
            val socket = ServerSocket(0)
            serverSocket = socket
            acceptThread = Thread({
                while (!socket.isClosed) {
                    try {
                        val client = socket.accept()
                        Thread({ handle(client) }, "pocoymedia-${UUID.randomUUID()}").start()
                    } catch (_: Exception) {
                        break
                    }
                }
            }, "pocoymedia-accept").apply { isDaemon = true; start() }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun stop() {
        runCatching { serverSocket?.close() }
        serverSocket = null
        tokens.clear()
    }

    /** URL local para un archivo, o null si no se puede servir. */
    fun urlFor(file: File): String? {
        if (!start()) return null
        val ip = lanIp() ?: return null
        val token = tokens.entries.firstOrNull { it.value == file }?.key
            ?: UUID.randomUUID().toString().also { tokens[it] = file }
        return "http://$ip:$port/$token/${file.name}"
    }

    /** Resuelve un uri de la app (content://, file:// o ruta) a URL
     * local servible, o null si no es un archivo local. */
    fun urlForUri(uri: String): String? {
        val file = when {
            uri.startsWith("content://") -> {
                // Las descargas de la app viven en archivos reales;
                // content:// solo se sirve si apunta a un archivo
                // legible por ruta (MediaStore DATA). Si no, null.
                null
            }
            uri.startsWith("file://") -> File(uri.removePrefix("file://"))
            uri.startsWith("/") -> File(uri)
            else -> null
        } ?: return null
        if (!file.exists()) return null
        return urlFor(file)
    }

    private fun lanIp(): String? {
        return try {
            NetworkInterface.getNetworkInterfaces().toList()
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
                ?.hostAddress
        } catch (_: Exception) {
            null
        }
    }

    private fun handle(socket: Socket) {
        try {
            socket.soTimeout = 10_000
            val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val path = parts[1]
            var range: String? = null
            var line: String?
            while (reader.readLine().also { line = it } != null && line!!.isNotEmpty()) {
                if (line!!.startsWith("Range:", ignoreCase = true)) {
                    range = line!!.substringAfter(":").trim()
                }
            }
            val token = path.trimStart('/').substringBefore('/')
            val file = tokens[token] ?: run {
                writeResponse(socket.getOutputStream(), 404, "text/plain", "not found".toByteArray())
                return
            }
            val length = file.length()
            val mime = mimeFor(file.name)
            val out = socket.getOutputStream()
            if (range != null) {
                val m = Regex("bytes=(\\d*)-(\\d*)").find(range)
                val start = m?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
                val end = m?.groupValues?.getOrNull(2)?.toLongOrNull()?.takeIf { it < length }
                    ?: (length - 1)
                val count = (end - start + 1).coerceAtLeast(0L)
                val headers = "HTTP/1.1 206 Partial Content\r\n" +
                    "Content-Type: $mime\r\n" +
                    "Content-Length: $count\r\n" +
                    "Content-Range: bytes $start-$end/$length\r\n" +
                    "Accept-Ranges: bytes\r\n\r\n"
                out.write(headers.toByteArray())
                file.inputStream().use { input ->
                    input.skip(start)
                    copyRange(input, out, count)
                }
            } else {
                val headers = "HTTP/1.1 200 OK\r\n" +
                    "Content-Type: $mime\r\n" +
                    "Content-Length: $length\r\n" +
                    "Accept-Ranges: bytes\r\n\r\n"
                out.write(headers.toByteArray())
                file.inputStream().use { it.copyTo(out) }
            }
            out.flush()
        } catch (_: Exception) {
            // El receptor cortó: nada que hacer.
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun writeResponse(out: OutputStream, code: Int, mime: String, body: ByteArray) {
        val headers = "HTTP/1.1 $code\r\nContent-Type: $mime\r\nContent-Length: ${body.size}\r\n\r\n"
        out.write(headers.toByteArray())
        out.write(body)
        out.flush()
    }

    private fun copyRange(input: java.io.InputStream, out: OutputStream, count: Long) {
        val buffer = ByteArray(64 * 1024)
        var remaining = count
        while (remaining > 0) {
            val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
            if (read <= 0) break
            out.write(buffer, 0, read)
            remaining -= read
        }
    }

    private fun mimeFor(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "mp3" -> "audio/mpeg"
        "flac" -> "audio/flac"
        "wav" -> "audio/x-wav"
        "ogg", "opus" -> "audio/ogg"
        "m4a" -> "audio/mp4"
        "mp4" -> "video/mp4"
        "webm" -> "video/webm"
        else -> "application/octet-stream"
    }
}

// ---------------------------------------------------------------------
// Cast (Google Cast): CastPlayer de media3-cast. La conexión se elige
// con el diálogo del sistema (MediaRouteButton invisible en la hoja);
// una vez conectado, CastPlayer toma la sesión solo.
// ---------------------------------------------------------------------
class CastSink(context: Context) : RemoteSink {
    private val castPlayer: CastPlayer? = runCatching {
        // CastPlayer pide CastContext, no Context: se obtiene la instancia
        // compartida (requiere el CastOptionsProvider del manifiesto).
        CastPlayer(CastContext.getSharedInstance(context))
    }.getOrNull()

    /** true cuando hay sesión Cast activa (lo avisa el listener). */
    private var sessionAvailable = false

    /** Lo llama AudioOutputManager cuando cambia la sesión. */
    var onSessionChanged: ((Boolean) -> Unit)? = null

    init {
        castPlayer?.setSessionAvailabilityListener(
            object : SessionAvailabilityListener {
                override fun onCastSessionAvailable() {
                    sessionAvailable = true
                    onSessionChanged?.invoke(true)
                }

                override fun onCastSessionUnavailable() {
                    sessionAvailable = false
                    onSessionChanged?.invoke(false)
                }
            }
        )
    }

    override val isCasting: Boolean
        get() = sessionAvailable && castPlayer?.isCastSessionAvailable == true

    override fun load(url: String, track: PlayerTrack) {
        val player = castPlayer ?: return
        val metadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.channel)
            .build()
        player.setMediaItem(
            ExoMediaItem.Builder().setUri(url).setMediaMetadata(metadata).build()
        )
        player.prepare()
        player.play()
    }

    override fun play() {
        castPlayer?.play()
    }

    override fun pause() {
        castPlayer?.pause()
    }

    override fun seekTo(positionMs: Long) {
        castPlayer?.seekTo(positionMs)
    }

    override fun stop() {
        castPlayer?.stop()
    }

    override fun setVolume(volume: Float) {
        castPlayer?.volume = volume
    }

    override val positionMs: Long get() = castPlayer?.currentPosition ?: 0L
    override val durationMs: Long get() = castPlayer?.duration?.takeIf { it > 0 } ?: 0L
    override val isPlaying: Boolean get() = castPlayer?.isPlaying == true
}

// ---------------------------------------------------------------------
// DLNA: SOAP a AVTransport/RenderingControl. La posición se sondea
// cada 2 s en su propio scope (nunca en el hilo principal).
// ---------------------------------------------------------------------
class DlnaSink(
    private val controlUrl: String,
    private val deviceName: String
) : RemoteSink {
    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollJob: kotlinx.coroutines.Job? = null

    @Volatile private var _positionMs: Long = 0L
    @Volatile private var _durationMs: Long = 0L
    @Volatile private var _isPlaying: Boolean = false
    @Volatile private var active = false

    override val isCasting: Boolean get() = active
    override val positionMs: Long get() = _positionMs
    override val durationMs: Long get() = _durationMs
    override val isPlaying: Boolean get() = _isPlaying

    private fun soap(action: String, service: String, body: String): String? {
        val envelope = """<?xml version="1.0" encoding="utf-8"?>
<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
<s:Body><u:$action xmlns:u="urn:schemas-upnp-org:service:$service:1">$body</u:$action></s:Body>
</s:Envelope>""".trimIndent()
        val request = Request.Builder()
            .url(controlUrl)
            .header("Content-Type", "text/xml; charset=\"utf-8\"")
            .header("SOAPAction", "\"urn:schemas-upnp-org:service:$service:1#$action\"")
            .post(envelope.toRequestBody("text/xml".toMediaType()))
            .build()
        return runCatching { client.newCall(request).execute().use { it.body?.string() } }.getOrNull()
    }

    private fun tag(xml: String?, name: String): String? {
        if (xml == null) return null
        return Regex("<$name>(.*?)</$name>", RegexOption.DOT_MATCHES_ALL).find(xml)?.groupValues?.getOrNull(1)
    }

    private fun parseTime(value: String?): Long {
        if (value == null) return 0L
        val parts = value.split(":").mapNotNull { it.toLongOrNull() }
        return when (parts.size) {
            3 -> ((parts[0] * 60 + parts[1]) * 60 + parts[2]) * 1000L
            2 -> (parts[0] * 60 + parts[1]) * 1000L
            else -> 0L
        }
    }

    override fun load(url: String, track: PlayerTrack) {
        active = true
        soap(
            "SetAVTransportURI", "AVTransport",
            "<InstanceID>0</InstanceID><CurrentURI>$url</CurrentURI><CurrentURIMetaData></CurrentURIMetaData>"
        )
        soap("Play", "AVTransport", "<InstanceID>0</InstanceID><Speed>1</Speed>")
        _isPlaying = true
        startPolling()
    }

    override fun play() {
        soap("Play", "AVTransport", "<InstanceID>0</InstanceID><Speed>1</Speed>")
        _isPlaying = true
    }

    override fun pause() {
        soap("Pause", "AVTransport", "<InstanceID>0</InstanceID>")
        _isPlaying = false
    }

    override fun seekTo(positionMs: Long) {
        val totalSeconds = positionMs / 1000
        val target = "%02d:%02d:%02d".format(
            totalSeconds / 3600, (totalSeconds % 3600) / 60, totalSeconds % 60
        )
        soap(
            "Seek", "AVTransport",
            "<InstanceID>0</InstanceID><Unit>REL_TIME</Unit><Target>$target</Target>"
        )
        _positionMs = positionMs
    }

    override fun stop() {
        soap("Stop", "AVTransport", "<InstanceID>0</InstanceID>")
        active = false
        _isPlaying = false
        pollJob?.cancel()
    }

    override fun setVolume(volume: Float) {
        val level = (volume * 100).toInt().coerceIn(0, 100)
        soap(
            "SetVolume", "RenderingControl",
            "<InstanceID>0</InstanceID><Channel>Master</Channel><DesiredVolume>$level</DesiredVolume>"
        )
    }

    private fun startPolling() {
        pollJob?.cancel()
        pollJob = scope.launch {
            while (isActive && active) {
                val info = soap("GetPositionInfo", "AVTransport", "<InstanceID>0</InstanceID>")
                _positionMs = parseTime(tag(info, "RelTime"))
                _durationMs = parseTime(tag(info, "TrackDuration"))
                val state = soap("GetTransportInfo", "AVTransport", "<InstanceID>0</InstanceID>")
                _isPlaying = tag(state, "CurrentTransportState") == "PLAYING"
                delay(2000)
            }
        }
    }
}

// ---------------------------------------------------------------------
// FCast v3 (futo-org/fcast, verificado por web): paquete u32 LE
// longitud (incl. opcode) + 1 byte opcode + JSON UTF-8. Puerto TCP
// 46899. Opcodes: Play=0, Pause=1, Resume=2, Stop=3, Seek=4,
// SetVolume=5, PlaybackUpdate=6, VolumeUpdate=7, PlaybackError=8,
// SetSpeed=9, Version=10, Ping=11, Pong=12, PlayUpdate=13,
// Initial=14, SetPlaylistItem=15, Event=16, SubscribeEvent=17,
// UnsubscribeEvent=18. El receptor manda Version al conectar; el
// sender responde Version {version:3}; v3: Initial + SubscribeEvent
// tipo 4 (MediaItemEnd). Ping cada 5 s.
// ---------------------------------------------------------------------
class FCastSink(
    private val host: String,
    private val port: Int,
    private val deviceName: String
) : RemoteSink {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var socket: Socket? = null
    private var readJob: kotlinx.coroutines.Job? = null
    private var pingJob: kotlinx.coroutines.Job? = null

    @Volatile private var _positionMs: Long = 0L
    @Volatile private var _durationMs: Long = 0L
    @Volatile private var _isPlaying: Boolean = false
    @Volatile private var connected = false

    /** Lo llama AudioOutputManager si se pierde la conexión. */
    var onDisconnected: (() -> Unit)? = null

    override val isCasting: Boolean get() = connected
    override val positionMs: Long get() = _positionMs
    override val durationMs: Long get() = _durationMs
    override val isPlaying: Boolean get() = _isPlaying

    fun connect(): Boolean {
        return try {
            val s = Socket()
            s.connect(InetSocketAddress(host, port), 5000)
            s.soTimeout = 8000
            socket = s
            connected = true
            readJob = scope.launch { readLoop(s) }
            pingJob = scope.launch {
                while (isActive && connected) {
                    delay(5000)
                    send(11, JSONObject())
                }
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun readLoop(socket: Socket) {
        try {
            val input = socket.getInputStream()
            val lenBuf = ByteArray(4)
            while (connected) {
                var read = 0
                while (read < 4) {
                    val n = input.read(lenBuf, read, 4 - read)
                    if (n < 0) return
                    read += n
                }
                val length = ByteBuffer.wrap(lenBuf).order(ByteOrder.LITTLE_ENDIAN).int
                if (length <= 0 || length > 1_000_000) return
                val payload = ByteArray(length)
                var got = 0
                while (got < length) {
                    val n = input.read(payload, got, length - got)
                    if (n < 0) return
                    got += n
                }
                val opcode = payload[0].toInt() and 0xFF
                val json = if (length > 1) {
                    JSONObject(String(payload, 1, length - 1, Charsets.UTF_8))
                } else JSONObject()
                handleMessage(opcode, json)
            }
        } catch (_: Exception) {
            // Se cortó: avisar para volver al teléfono.
        } finally {
            if (connected) {
                connected = false
                onDisconnected?.invoke()
            }
        }
    }

    private fun handleMessage(opcode: Int, json: JSONObject) {
        when (opcode) {
            10 -> { // Version del receptor: responder v3 + Initial + suscripción.
                send(10, JSONObject().put("version", 3))
                send(14, JSONObject().put("appName", "PocoyiTUBE Music").put("appVersion", "1.12.0"))
                send(17, JSONObject().put("event", JSONObject().put("type", 4)))
            }
            6 -> { // PlaybackUpdate
                _isPlaying = json.optInt("state", 1) == 0
                _positionMs = (json.optDouble("time", 0.0) * 1000).toLong()
                _durationMs = (json.optDouble("duration", 0.0) * 1000).toLong()
            }
            12 -> { /* Pong: el heartbeat sigue vivo. */ }
            8 -> { /* PlaybackError: el receptor no pudo. */ }
        }
    }

    private fun send(opcode: Int, json: JSONObject) {
        val socket = socket ?: return
        try {
            val bytes = json.toString().toByteArray(Charsets.UTF_8)
            val out = socket.getOutputStream()
            val header = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(bytes.size + 1).array()
            synchronized(out) {
                out.write(header)
                out.write(opcode)
                out.write(bytes)
                out.flush()
            }
        } catch (_: Exception) {
            // El socket murió: el readLoop avisará.
        }
    }

    override fun load(url: String, track: PlayerTrack) {
        val msg = JSONObject()
            .put("container", "")
            .put("url", url)
            .put("time", 0.0)
            .put("speed", 1.0)
            .put("volume", 1.0)
            .put("metadata", JSONObject().put("title", track.title).put("artist", track.channel))
        send(0, msg)
        _isPlaying = true
    }

    override fun play() {
        send(2, JSONObject())
        _isPlaying = true
    }

    override fun pause() {
        send(1, JSONObject())
        _isPlaying = false
    }

    override fun seekTo(positionMs: Long) {
        send(4, JSONObject().put("time", positionMs / 1000.0))
        _positionMs = positionMs
    }

    override fun stop() {
        send(3, JSONObject())
        disconnect()
    }

    override fun setVolume(volume: Float) {
        send(5, JSONObject().put("volume", volume.toDouble()))
    }

    fun disconnect() {
        connected = false
        readJob?.cancel()
        pingJob?.cancel()
        runCatching { socket?.close() }
        socket = null
    }
}

// ---------------------------------------------------------------------
// Manager: ruta actual, descubrimiento (mDNS + SSDP) y conexión.
// ---------------------------------------------------------------------
class AudioOutputManager(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val audioManager =
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mediaServer = LocalMediaServer(context)

    private val _route = MutableStateFlow(AudioRouteInfo.default())
    val route: StateFlow<AudioRouteInfo> = _route.asStateFlow()

    private val _devices = MutableStateFlow<List<DiscoveredDevice>>(emptyList())
    val devices: StateFlow<List<DiscoveredDevice>> = _devices.asStateFlow()

    private val _isDiscovering = MutableStateFlow(false)
    val isDiscovering: StateFlow<Boolean> = _isDiscovering.asStateFlow()

    /** Sink activo (Cast/DLNA/FCast) o null si suena en el teléfono.
     * MainActivity lo espeja a PlayerManager.remoteSink. */
    var remoteSink: RemoteSink? = null
        private set(value) {
            field = value
            _remoteSinkFlow.value = value
        }

    private val _remoteSinkFlow = MutableStateFlow<RemoteSink?>(null)
    val remoteSinkFlow: StateFlow<RemoteSink?> = _remoteSinkFlow.asStateFlow()

    /** Última posición/estado del receptor antes de desconectar:
     * el PlayerManager reanuda en local desde ahí. */
    private var lastRemotePositionMs: Long = 0L
    private var lastRemoteWasPlaying: Boolean = false

    fun lastRemoteState(): Pair<Long, Boolean> =
        lastRemotePositionMs to lastRemoteWasPlaying

    private fun captureRemoteState() {
        val sink = remoteSink ?: return
        lastRemotePositionMs = sink.positionMs
        lastRemoteWasPlaying = sink.isPlaying
    }

    val castSink = CastSink(context).also { sink ->
        sink.onSessionChanged = { available ->
            if (available) {
                remoteSink = sink
                _route.value = AudioRouteInfo(
                    label = currentCastName(),
                    kind = AudioRouteInfo.Kind.CAST,
                    isCasting = true
                )
            } else if (remoteSink === sink) {
                captureRemoteState()
                remoteSink = null
                refreshRoute()
            }
        }
    }

    /** El PlayerManager lo usa para volver al ExoPlayer al desconectar. */
    var onRemoteDisconnected: (() -> Unit)? = null

    private fun currentCastName(): String {
        return runCatching {
            val castContext = CastContext.getSharedInstance(context)
            castContext.sessionManager.currentCastSession?.castDevice?.friendlyName
        }.getOrNull() ?: "TV"
    }

    /** Lee la salida real: Bluetooth A2DP conectado o el teléfono. */
    fun refreshRoute() {
        if (remoteSink?.isCasting == true) return
        val bt = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .firstOrNull { it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }
        _route.value = if (bt != null) {
            AudioRouteInfo(bt.productName?.toString() ?: "Bluetooth", AudioRouteInfo.Kind.BLUETOOTH)
        } else {
            AudioRouteInfo.default()
        }
    }

    /** URL que se le pasa al receptor: remota tal cual, local por el
     * servidor HTTP embebido. Null si no se puede servir. */
    fun remoteUrlFor(uri: String): String? {
        if (uri.startsWith("http://") || uri.startsWith("https://")) return uri
        return mediaServer.urlForUri(uri)
    }

    /** Abre el selector de salida del sistema (API 34+); si no,
     * abre los ajustes de Bluetooth. */
    fun showSystemOutputSwitcher() {
        if (Build.VERSION.SDK_INT >= 34) {
            runCatching {
                context.getSystemService(MediaRouter2::class.java)
                    ?.showSystemOutputSwitcher()
            }.onFailure {
                openBluetoothSettings()
            }
        } else {
            openBluetoothSettings()
        }
    }

    fun openBluetoothSettings() {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    // -- Descubrimiento -------------------------------------------------

    private var discoveryJob: kotlinx.coroutines.Job? = null

    fun startDiscovery() {
        if (_isDiscovering.value) return
        _isDiscovering.value = true
        _devices.value = emptyList()
        discoveryJob = scope.launch {
            // mDNS: Cast y FCast (NsdManager no expone el puerto sin
            // resolver; se resuelve en el listener).
            launch { discoverMdns("_googlecast._tcp", AudioRouteInfo.Kind.CAST) }
            launch { discoverMdns("_fcast._tcp", AudioRouteInfo.Kind.FCAST) }
            // SSDP: DLNA (MediaRenderer).
            launch { discoverSsdp() }
            delay(15_000)
            _isDiscovering.value = false
        }
    }

    fun stopDiscovery() {
        discoveryJob?.cancel()
        _isDiscovering.value = false
    }

    private fun addDevice(device: DiscoveredDevice) {
        val current = _devices.value
        if (current.any { it.id == device.id }) return
        _devices.value = current + device
    }

    private suspend fun discoverMdns(serviceType: String, kind: AudioRouteInfo.Kind) {
        withContext(Dispatchers.IO) {
            val nsd = context.getSystemService(Context.NSD_SERVICE) as android.net.nsd.NsdManager
            val listener = object : android.net.nsd.NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(regType: String) {}
                override fun onServiceFound(service: android.net.nsd.NsdServiceInfo) {
                    nsd.resolveService(service, object : android.net.nsd.NsdManager.ResolveListener {
                        override fun onResolveFailed(info: android.net.nsd.NsdServiceInfo, errorCode: Int) {}
                        override fun onServiceResolved(info: android.net.nsd.NsdServiceInfo) {
                            val host = info.host?.hostAddress
                            val port = info.port
                            if (host != null) {
                                addDevice(
                                    DiscoveredDevice(
                                        id = "$kind-$host:$port",
                                        name = info.serviceName,
                                        kind = kind,
                                        address = host,
                                        port = port
                                    )
                                )
                            }
                        }
                    })
                }
                override fun onServiceLost(service: android.net.nsd.NsdServiceInfo) {}
                override fun onDiscoveryStopped(serviceType: String) {}
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            }
            runCatching {
                nsd.discoverServices(serviceType, android.net.nsd.NsdManager.PROTOCOL_DNS_SD, listener)
                delay(12_000)
                nsd.stopServiceDiscovery(listener)
            }
        }
    }

    private suspend fun discoverSsdp() {
        withContext(Dispatchers.IO) {
            val http = OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .build()
            val found = mutableMapOf<String, String>() // location -> usn
            runCatching {
                val socket = MulticastSocket(1900).apply {
                    soTimeout = 5000
                    joinGroup(InetAddress.getByName("239.255.255.250"))
                }
                val search = ("M-SEARCH * HTTP/1.1\r\n" +
                    "HOST: 239.255.255.250:1900\r\n" +
                    "MAN: \"ns=01\"\r\n" +
                    "MX: 3\r\n" +
                    "ST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n\r\n")
                    .toByteArray()
                val packet = DatagramPacket(
                    search, search.size,
                    InetAddress.getByName("239.255.255.250"), 1900
                )
                socket.send(packet)
                val buffer = ByteArray(4096)
                val deadline = System.currentTimeMillis() + 5000
                while (System.currentTimeMillis() < deadline) {
                    try {
                        val recv = DatagramPacket(buffer, buffer.size)
                        socket.receive(recv)
                        val text = String(recv.data, 0, recv.length)
                        val location = Regex("LOCATION:\\s*(.+)", RegexOption.IGNORE_CASE)
                            .find(text)?.groupValues?.getOrNull(1)?.trim()
                        val usn = Regex("USN:\\s*(.+)", RegexOption.IGNORE_CASE)
                            .find(text)?.groupValues?.getOrNull(1)?.trim() ?: location
                        if (location != null && usn != null) found[location] = usn
                    } catch (_: java.net.SocketTimeoutException) {
                        break
                    }
                }
                runCatching { socket.leaveGroup(InetAddress.getByName("239.255.255.250")) }
                socket.close()
            }
            // Descripción XML de cada renderizador: nombre + controlURL.
            for ((location, usn) in found) {
                val xml = runCatching {
                    http.newCall(Request.Builder().url(location).build())
                        .execute().use { it.body?.string() }
                }.getOrNull() ?: continue
                val name = Regex("<friendlyName>(.*?)</friendlyName>", RegexOption.DOT_MATCHES_ALL)
                    .find(xml)?.groupValues?.getOrNull(1) ?: "TV DLNA"
                val controlPath = Regex(
                    "<serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>.*?<controlURL>(.*?)</controlURL>",
                    RegexOption.DOT_MATCHES_ALL
                ).find(xml)?.groupValues?.getOrNull(1)
                val base = location.substringBeforeLast("/")
                val controlUrl = controlPath?.let {
                    if (it.startsWith("http")) it else "$base$it"
                }
                if (controlUrl != null) {
                    addDevice(
                        DiscoveredDevice(
                            id = "dlna-$usn",
                            name = name,
                            kind = AudioRouteInfo.Kind.DLNA,
                            locationUrl = location,
                            controlUrl = controlUrl
                        )
                    )
                }
            }
        }
    }

    // -- Conexión --------------------------------------------------------

    /** Conecta a un dispositivo descubierto. onResult(true) = listo
     * para castear; onResult(false, motivo) = falló. Para Cast, la
     * conexión real se elige en el diálogo del sistema (la hoja abre
     * el picker); aquí solo se registra el intento. */
    fun connect(device: DiscoveredDevice, onResult: (Boolean, String?) -> Unit) {
        when (device.kind) {
            AudioRouteInfo.Kind.CAST -> {
                // El picker del sistema decide; el CastSink avisa
                // cuando la sesión queda. No hay nada que conectar
                // aquí sin el diálogo.
                onResult(true, null)
            }
            AudioRouteInfo.Kind.DLNA -> {
                val controlUrl = device.controlUrl
                if (controlUrl == null) {
                    onResult(false, "Sin URL de control")
                    return
                }
                remoteSink = DlnaSink(controlUrl, device.name)
                _route.value = AudioRouteInfo(device.name, AudioRouteInfo.Kind.DLNA, isCasting = true)
                onResult(true, null)
            }
            AudioRouteInfo.Kind.FCAST -> {
                val host = device.address
                val port = device.port ?: 46899
                if (host == null) {
                    onResult(false, "Sin dirección")
                    return
                }
                scope.launch {
                    val sink = FCastSink(host, port, device.name)
                    sink.onDisconnected = { disconnect() }
                    val ok = sink.connect()
                    withContext(Dispatchers.Main) {
                        if (ok) {
                            remoteSink = sink
                            _route.value = AudioRouteInfo(
                                device.name, AudioRouteInfo.Kind.FCAST, isCasting = true
                            )
                            onResult(true, null)
                        } else {
                            onResult(false, "Could not connect to ${device.name}")
                        }
                    }
                }
            }
            else -> onResult(false, null)
        }
    }

    /** Vuelve al teléfono: para el sink, cierra el servidor y
     * reanuda en local (lo hace el PlayerManager vía callback). */
    fun disconnect() {
        captureRemoteState()
        (remoteSink as? DlnaSink)?.stop()
        (remoteSink as? FCastSink)?.disconnect()
        remoteSink = null
        mediaServer.stop()
        refreshRoute()
        onRemoteDisconnected?.invoke()
    }
}

// ---------------------------------------------------------------------
// CastOptionsProvider (manifiesto): receptor por defecto, sin sesión
// multimedia propia, sin reanudar sesiones guardadas, y al terminar
// la sesión se detiene la app receptora.
// ---------------------------------------------------------------------
class PocoyiCastOptionsProvider : OptionsProvider {
    override fun getCastOptions(context: Context): CastOptions {
        return CastOptions.Builder()
            .setReceiverApplicationId(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID)
            // mediaSessionEnabled NO es de CastOptions.Builder: vive en
            // CastMediaOptions (la app ya tiene su propia MediaSession, la
            // del Cast SDK no debe crear otra).
            .setCastMediaOptions(
                CastMediaOptions.Builder().setMediaSessionEnabled(false).build()
            )
            .setResumeSavedSession(false)
            .setStopReceiverApplicationWhenEndingSession(true)
            .build()
    }

    override fun getAdditionalSessionProviders(context: Context): List<SessionProvider>? = null
}
