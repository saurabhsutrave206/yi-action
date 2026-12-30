package com.example.yiconnect

import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.view.Gravity
import android.view.View
import android.webkit.DownloadListener
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import org.json.JSONObject
import java.net.InetSocketAddress
import java.net.Socket
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val host = "192.168.42.1"
    private val controlPort = 7878
    private var cameraSocket: Socket? = null
    private var token: Int? = null
    private var rtspUrl = "rtsp://192.168.42.1/live"
    private var player: ExoPlayer? = null
    private lateinit var playerView: PlayerView
    private lateinit var statusText: TextView
    private lateinit var logText: TextView
    private lateinit var recordButton: Button
    private var isRecording = false

    private val bg = Color.rgb(13, 17, 23)
    private val panel = Color.rgb(25, 32, 42)
    private val accent = Color.rgb(0, 190, 160)
    private val white = Color.rgb(238, 243, 248)
    private val muted = Color.rgb(150, 163, 178)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        log("YI Connect ready. Join the camera Wi-Fi, then tap Connect & Live View.")
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            setPadding(dp(16), dp(18), dp(16), dp(12))
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(this).apply {
            text = "YI CONNECT"
            textSize = 22f
            setTextColor(white)
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
        }
        header.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(TextView(this).apply {
            text = "Z16  •  YI 4K"
            textSize = 12f
            setTextColor(accent)
        })
        root.addView(header)

        statusText = TextView(this).apply {
            text = "NOT CONNECTED  •  Join YI camera Wi-Fi"
            textSize = 12f
            setTextColor(muted)
            setPadding(0, dp(8), 0, dp(12))
        }
        root.addView(statusText)

        playerView = PlayerView(this).apply {
            useController = false
            setBackgroundColor(Color.BLACK)
            layoutParams = LinearLayout.LayoutParams(-1, dp(220))
        }
        root.addView(playerView)

        val liveButton = actionButton("CONNECT & LIVE VIEW", accent, Color.BLACK)
        liveButton.setOnClickListener { connectAndPreview() }
        root.addView(liveButton)

        val captureRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val photoButton = actionButton("PHOTO", panel, white)
        photoButton.setOnClickListener { takePhoto() }
        captureRow.addView(photoButton, LinearLayout.LayoutParams(0, dp(48), 1f))

        recordButton = actionButton("●  RECORD", Color.rgb(95, 35, 42), white)
        recordButton.setOnClickListener {
            if (isRecording) stopRecording() else startRecording()
        }
        val recordParams = LinearLayout.LayoutParams(0, dp(48), 1f).apply {
            marginStart = dp(8)
        }
        captureRow.addView(recordButton, recordParams)
        root.addView(captureRow)

        val toolsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val batteryButton = actionButton("BATTERY", panel, white)
        batteryButton.setOnClickListener { queryBattery() }
        toolsRow.addView(batteryButton, LinearLayout.LayoutParams(0, dp(44), 1f))

        val storageButton = actionButton("SD CARD", panel, white)
        storageButton.setOnClickListener { queryStorage() }
        val storageParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply {
            marginStart = dp(6)
        }
        toolsRow.addView(storageButton, storageParams)

        val galleryButton = actionButton("MEDIA", panel, white)
        galleryButton.setOnClickListener { openCameraMedia() }
        val galleryParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply {
            marginStart = dp(6)
        }
        toolsRow.addView(galleryButton, galleryParams)
        root.addView(toolsRow)

        val disconnectButton = actionButton("STOP LIVE VIEW  /  DISCONNECT", panel, muted)
        disconnectButton.setOnClickListener { stopLiveView() }
        root.addView(disconnectButton)

        val logTitle = TextView(this).apply {
            text = "CAMERA LOG"
            textSize = 11f
            setTextColor(accent)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(12), 0, dp(6))
        }
        root.addView(logTitle)

        logText = TextView(this).apply {
            textSize = 11f
            setTextColor(muted)
            setTextIsSelectable(true)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            setBackgroundColor(panel)
            text = "Waiting for camera..."
        }
        root.addView(ScrollView(this).apply {
            isFillViewport = true
            addView(logText)
        }, LinearLayout.LayoutParams(-1, 0, 1f))

        setContentView(root)
    }

    private fun actionButton(label: String, color: Int, textColor: Int): Button =
        Button(this).apply {
            text = label
            textSize = 11f
            isAllCaps = false
            setTextColor(textColor)
            setBackgroundColor(color)
            minHeight = dp(42)
            setPadding(dp(6), 0, dp(6), 0)
        }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun log(message: String) {
        runOnUiThread {
            val stamp = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
            if (::logText.isInitialized) {
                logText.append("\n[$stamp] $message")
            }
        }
    }

    private fun setStatus(message: String) {
        runOnUiThread { statusText.text = message }
    }

    private fun connectAndPreview() {
        worker.execute {
            try {
                setStatus("CONNECTING TO YI CAMERA…")
                val socket = ensureSession()
                val command = JSONObject().apply {
                    put("msg_id", 259)
                    put("token", token)
                    put("param", "none_force")
                }
                val response = sendCommand(socket, command, 259)
                if (response.optInt("rval", -1) != 0) {
                    throw IllegalStateException("Viewfinder rejected: $response")
                }
                log("Viewfinder command accepted.")
                setStatus("CAMERA CONNECTED  •  STARTING LIVE STREAM")
                runOnUiThread { startPlayer() }
            } catch (e: Exception) {
                log("CONNECT ERROR: ${e.message}")
                setStatus("CONNECTION FAILED  •  Check camera Wi-Fi")
            }
        }
    }

    private fun ensureSession(): Socket {
        val current = cameraSocket
        if (current != null && current.isConnected && !current.isClosed && token != null) {
            return current
        }

        closeControlSocket()
        log("Opening control connection $host:$controlPort")
        val socket = Socket()
        socket.connect(InetSocketAddress(host, controlPort), 6000)
        socket.soTimeout = 7000
        socket.keepAlive = true

        val request = JSONObject().apply {
            put("msg_id", 257)
            put("token", 0)
        }
        writeJson(socket, request)
        val response = readForMessageId(socket, 257)
        if (response.optInt("rval", -1) != 0) {
            socket.close()
            throw IllegalStateException("Token request failed: $response")
        }

        val newToken = response.optInt("param", -1)
        if (newToken < 0) {
            socket.close()
            throw IllegalStateException("Camera did not return a valid token: $response")
        }

        token = newToken
        rtspUrl = response.optString("rtsp", "rtsp://$host/live")
        cameraSocket = socket
        log("Authenticated. Model=${response.optString("model", "unknown")}, token=$newToken")
        log("Camera RTSP URL: $rtspUrl")
        setStatus("CAMERA AUTHENTICATED  •  TOKEN RECEIVED")
        return socket
    }

    private fun sendCommand(socket: Socket, command: JSONObject, expectedId: Int): JSONObject {
        socket.soTimeout = 7000
        writeJson(socket, command)
        return readForMessageId(socket, expectedId)
    }

    private fun writeJson(socket: Socket, json: JSONObject) {
        val message = json.toString()
        socket.getOutputStream().apply {
            write((message + "\n").toByteArray(Charsets.UTF_8))
            flush()
        }
        log("TX $message")
    }

    private fun readForMessageId(socket: Socket, expectedId: Int): JSONObject {
        repeat(40) {
            val raw = readJsonObject(socket)
            val json = JSONObject(raw)
            val id = json.optInt("msg_id", -1)
            if (id == expectedId) {
                log("RX $raw")
                return json
            }
            if (id == 7) {
                log("EVENT ${json.optString("type", "unknown")}" +
                    json.optString("param").takeIf { it.isNotEmpty() }?.let { " : $it" }.orEmpty())
            } else {
                log("OTHER $raw")
            }
        }
        throw IllegalStateException("No response for camera command $expectedId")
    }

    private fun readJsonObject(socket: Socket): String {
        val input = socket.getInputStream()
        val result = StringBuilder()
        var depth = 0
        var started = false
        var inString = false
        var escaped = false

        while (true) {
            val value = input.read()
            if (value == -1) throw IllegalStateException("Camera closed control connection")
            val c = value.toChar()

            if (!started) {
                if (c == '{') {
                    started = true
                    depth = 1
                    result.append(c)
                }
                continue
            }

            result.append(c)
            if (inString) {
                if (escaped) escaped = false
                else if (c == '\\') escaped = true
                else if (c == '"') inString = false
                continue
            }

            when (c) {
                '"' -> inString = true
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return result.toString()
                }
            }
        }
    }

    private fun runCommand(label: String, msgId: Int, extras: JSONObject = JSONObject(),
                           onSuccess: ((JSONObject) -> Unit)? = null) {
        worker.execute {
            try {
                val socket = ensureSession()
                val command = JSONObject().apply {
                    put("msg_id", msgId)
                    put("token", token)
                    val keys = extras.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        put(key, extras.get(key))
                    }
                }
                val response = sendCommand(socket, command, msgId)
                if (response.optInt("rval", -1) != 0) {
                    throw IllegalStateException("$label rejected: $response")
                }
                log("$label accepted.")
                onSuccess?.invoke(response)
            } catch (e: Exception) {
                log("$label failed: ${e.message}")
            }
        }
    }

    private fun takePhoto() {
        runCommand("Photo capture", 769) {
            runOnUiThread {
                Toast.makeText(this, "Photo command accepted by camera", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun startRecording() {
        runCommand("Start recording", 513) {
            isRecording = true
            runOnUiThread { recordButton.text = "■  STOP RECORDING" }
        }
    }

    private fun stopRecording() {
        runCommand("Stop recording", 514) {
            isRecording = false
            runOnUiThread { recordButton.text = "●  RECORD" }
        }
    }

    private fun queryBattery() {
        runCommand("Battery query", 13) { response ->
            log("Battery: ${response.optString("param", "unknown")}%")
        }
    }

    private fun queryStorage() {
        runCommand("SD free-space query", 5, JSONObject().put("type", "free")) { response ->
            val bytes = response.optLong("param", -1)
            val readable = if (bytes >= 0) String.format(Locale.US, "%.2f GB free", bytes / 1_000_000_000.0)
                else "Unknown"
            log("SD card: $readable")
        }
    }

    private fun stopLiveView() {
        worker.execute {
            try {
                val socket = cameraSocket
                val sessionToken = token
                if (socket != null && sessionToken != null && !socket.isClosed) {
                    val command = JSONObject().apply {
                        put("msg_id", 260)
                        put("token", sessionToken)
                    }
                    sendCommand(socket, command, 260)
                    log("Viewfinder stopped.")
                }
            } catch (e: Exception) {
                log("Stop viewfinder: ${e.message}")
            } finally {
                runOnUiThread {
                    player?.pause()
                    player?.clearMediaItems()
                    setStatus("LIVE VIEW STOPPED")
                }
            }
        }
    }

    private fun startPlayer() {
        if (player == null) {
            player = ExoPlayer.Builder(this).build().also { exo ->
                exo.addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (playbackState == Player.STATE_READY) {
                            setStatus("LIVE  •  YI 4K CONNECTED")
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        log("RTSP PLAYER ERROR: ${error.errorCodeName} — ${error.message}")
                        setStatus("CAMERA CONNECTED  •  STREAM ERROR")
                    }
                })
                playerView.player = exo
            }
        }

        player?.apply {
            stop()
            clearMediaItems()
            setMediaItem(MediaItem.fromUri(rtspUrl))
            prepare()
            playWhenReady = true
        }
        log("Opening live stream: $rtspUrl")
    }

    private fun openCameraMedia() {
        val webView = WebView(this).apply {
            settings.javaScriptEnabled = false
            settings.domStorageEnabled = false
            webViewClient = WebViewClient()
            setBackgroundColor(Color.WHITE)
            setDownloadListener(DownloadListener { url, _, contentDisposition, mimeType, _ ->
                try {
                    val request = DownloadManager.Request(Uri.parse(url))
                        .setTitle("YI camera media")
                        .setDescription("Downloading from YI 4K")
                        .setMimeType(mimeType)
                        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                        .setAllowedOverMetered(true)
                        .setAllowedOverRoaming(false)
                    val filename = android.webkit.URLUtil.guessFileName(url, contentDisposition, mimeType)
                    request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, filename)
                    val manager = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
                    manager.enqueue(request)
                    Toast.makeText(this@MainActivity, "Download started: $filename", Toast.LENGTH_LONG).show()
                } catch (e: Exception) {
                    Toast.makeText(this@MainActivity, "Download failed: ${e.message}", Toast.LENGTH_LONG).show()
                }
            })
        }
        AlertDialog.Builder(this)
            .setTitle("YI Camera Media")
            .setView(webView)
            .setPositiveButton("Close") { _, _ -> webView.destroy() }
            .create()
            .also { dialog ->
                dialog.setOnShowListener {
                    webView.loadUrl("http://$host/")
                }
                dialog.show()
                dialog.window?.setLayout(
                    (resources.displayMetrics.widthPixels * 0.94).toInt(),
                    (resources.displayMetrics.heightPixels * 0.82).toInt()
                )
            }
    }

    private fun closeControlSocket() {
        try { cameraSocket?.close() } catch (_: Exception) {}
        cameraSocket = null
        token = null
    }

    override fun onStop() {
        player?.pause()
        super.onStop()
    }

    override fun onDestroy() {
        try { playerView.player = null } catch (_: Exception) {}
        player?.release()
        player = null
        closeControlSocket()
        worker.shutdownNow()
        super.onDestroy()
    }
}
