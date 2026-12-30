package com.example.yiconnect

import android.app.*
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.content.ContentValues
import android.provider.MediaStore
import android.os.Environment
import android.view.*
import android.widget.SeekBar
import android.widget.*
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.load
import coil.ImageLoader
import coil.disk.DiskCache
import coil.request.CachePolicy
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.InetSocketAddress
import java.net.HttpURLConnection
import java.net.URL
import java.net.Socket
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

data class CameraMedia(val name: String, val url: String, val video: Boolean)

class MainActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    // Keep slow HTTP media work away from the camera-control socket queue.
    private val mediaExecutor = Executors.newFixedThreadPool(3)
    private val imageLoader by lazy {
        ImageLoader.Builder(this)
            .diskCache { DiskCache.Builder().directory(cacheDir.resolve("yi_media_cache")).maxSizePercent(0.03).build() }
            .build()
    }
    @Volatile private var editorConnection: HttpURLConnection? = null
    @Volatile private var editorLoadTask: java.util.concurrent.Future<*>? = null
    private var editorProgressDialog: ProgressDialog? = null
    @Volatile private var editorLoadToken = 0
    private val galleryScanInProgress = AtomicBoolean(false)
    private val host = "192.168.42.1"
    private var socket: Socket? = null
    private var token: Int? = null
    private var streamUrl = "rtsp://192.168.42.1:554/live"
    private var player: ExoPlayer? = null
    private lateinit var preview: PlayerView
    private lateinit var status: TextView
    private lateinit var battery: TextView
    private lateinit var body: FrameLayout
    private lateinit var logView: TextView
    private lateinit var recButton: Button
    private lateinit var connectButton: Button
    private lateinit var adapter: MediaAdapter
    private val config = linkedMapOf<String, String>()
    @Volatile private var recording = false
    @Volatile private var cameraConnected = false
    private var tab = "PHOTO"

    private val bg = Color.rgb(13, 17, 23)
    private val panel = Color.rgb(27, 36, 47)
    private val accent = Color.rgb(0, 200, 165)
    private val white = Color.rgb(240, 244, 248)
    private val muted = Color.rgb(150, 163, 178)
    private val red = Color.rgb(175, 48, 57)

    // The camera configuration is the source of truth. No setting-key allowlist is used.


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        window.decorView.systemUiVisibility = 0
        buildUi()
        log("Ready. Connect your phone to the YI camera Wi-Fi.")
    }

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun label(s: String, size: Float = 13f, color: Int = white) =
        TextView(this).apply { text = s; textSize = size; setTextColor(color) }

    private fun rounded(color: Int, radius: Int = 12) =
        android.graphics.drawable.GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
        }

    private val tabButtons = linkedMapOf<String, Button>()

    private fun makeButton(s: String, color: Int = panel, fg: Int = white) =
        Button(this).apply {
            text = s
            textSize = 11f
            isAllCaps = false
            setTextColor(fg)
            background = rounded(color, 12)
            stateListAnimator = null
            minHeight = dp(42)
            setPadding(dp(9), 0, dp(9), 0)
        }

    private fun updateTabSelection() {
        tabButtons.forEach { (name, button) ->
            val active = name == tab
            button.background = rounded(if (active) accent else panel, 14)
            button.setTextColor(if (active) Color.BLACK else muted)
            button.alpha = if (active) 1f else 0.86f
        }
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(8))
            setBackgroundColor(bg)
        }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val brand = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        brand.addView(label("YI CONNECT", 21f).apply {
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            letterSpacing = 0.06f
        })
        brand.addView(label("YOUR CAMERA, AT A GLANCE", 9f, muted).apply { letterSpacing = 0.08f })
        head.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        battery = label("--%", 12f, accent).apply {
            background = rounded(panel, 14)
            setPadding(dp(12), dp(7), dp(12), dp(7))
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        head.addView(battery)
        root.addView(head)

        status = label("●  NOT CONNECTED  ·  JOIN YI 4K WI-FI", 10f, muted).apply {
            background = rounded(panel, 10)
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        root.addView(status, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        val previewFrame = FrameLayout(this).apply {
            background = rounded(Color.BLACK, 18)
            clipToOutline = true
        }
        preview = PlayerView(this).apply {
            useController = false
            setBackgroundColor(Color.BLACK)
        }
        previewFrame.addView(preview, FrameLayout.LayoutParams(-1, -1))
        connectButton = makeButton("CONNECT  ·  START LIVE VIEW", accent, Color.BLACK).apply {
            textSize = 12f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setOnClickListener { connectCamera() }
        }
        val connectParams = FrameLayout.LayoutParams(-1, dp(48), Gravity.BOTTOM).apply {
            setMargins(dp(12), 0, dp(12), dp(12))
        }
        previewFrame.addView(connectButton, connectParams)
        root.addView(previewFrame, LinearLayout.LayoutParams(-1, dp(214)).apply {
            topMargin = dp(10)
        })

        val tabs = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, dp(10))
        }
        tabButtons.clear()
        listOf("PHOTO", "VIDEO", "GALLERY", "SETTINGS").forEach { name ->
            val tabButton = makeButton(name).apply {
                textSize = 10f
                setOnClickListener {
                    showTab(name)
                    if (name == "PHOTO" || name == "VIDEO") switchCameraMode(name)
                }
            }
            tabButtons[name] = tabButton
            tabs.addView(tabButton, LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                if (name != "PHOTO") marginStart = dp(5)
            })
        }
        root.addView(tabs)
        body = FrameLayout(this)
        root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        logView = label("Ready when your camera is connected.", 9f, muted).apply {
            maxLines = 1
            alpha = 0.75f
            setPadding(dp(2), dp(4), dp(2), 0)
        }
        root.addView(logView)
        adapter = MediaAdapter()
        setContentView(root)
        showTab("PHOTO")
    }

    private fun log(s: String) {
        runOnUiThread {
            if (!::logView.isInitialized) return@runOnUiThread
            val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
            logView.text = "[" + time + "] " + s
        }
    }

    private fun showTab(name: String) {
        tab = name
        updateTabSelection()
        body.removeAllViews()
        preview.visibility = if (name == "PHOTO" || name == "VIDEO") View.VISIBLE else View.GONE
        when (name) {
            "PHOTO" -> showMode("PHOTO")
            "VIDEO" -> showMode("VIDEO")
            "GALLERY" -> showGallery()
            "SETTINGS" -> showSettings()
        }
    }

    private fun column(): LinearLayout {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(2), dp(6), dp(2), dp(10))
        }
        body.addView(ScrollView(this).apply { addView(col) }, FrameLayout.LayoutParams(-1, -1))
        return col
    }

    private fun settingGroup(key: String): String {
        val k = key.lowercase(Locale.US)
        return when {
            k.contains("photo") || k.contains("capture") || k.contains("burst") ||
                k.contains("selftime") || k.contains("meter") -> "PHOTO"
            k.contains("video") || k.contains("record") || k.contains("loop") ||
                k.contains("timelapse") || k.contains("low_light") -> "VIDEO"
            k.contains("iso") || k.contains("white_balance") || k == "wb" ||
                k == "ev" || k.contains("exposure") || k.contains("shutter") -> "EXPOSURE"
            k.contains("eis") || k.contains("stabil") || k.contains("fov") ||
                k.contains("rotate") -> "IMAGE"
            else -> "OTHER"
        }
    }

    private fun showMode(mode: String) {
        val col = column()
        col.addView(label(if (mode == "PHOTO") "PHOTO MODE" else "VIDEO MODE", 17f))
        col.addView(label("Live preview • Camera settings are listed below", 11f, muted))
        // Keep the shutter/record control above the long, camera-discovered settings list.
        if (mode == "PHOTO") {
            col.addView(makeButton("●   CAPTURE PHOTO", accent, Color.BLACK).apply {
                textSize = 17f
                setOnClickListener { capturePhoto() }
            }, LinearLayout.LayoutParams(-1, dp(72)).apply { topMargin = dp(10) })
            col.addView(label("Saved to the camera microSD card.", 11f, muted))
        } else {
            recButton = makeButton(if (recording) "■   STOP RECORDING" else "●   START RECORDING",
                if (recording) red else Color.rgb(100, 35, 45), white).apply {
                textSize = 16f
                setOnClickListener { if (recording) stopRecording() else startRecording() }
            }
            col.addView(recButton, LinearLayout.LayoutParams(-1, dp(70)).apply { topMargin = dp(10) })
            col.addView(label("Video is saved to the camera microSD card.", 11f, muted))
        }
        val groups = if (mode == "PHOTO") listOf("PHOTO", "EXPOSURE", "IMAGE", "OTHER")
                     else listOf("VIDEO", "EXPOSURE", "IMAGE", "OTHER")
        groups.forEach { group ->
            val keys = config.keys.filter { settingGroup(it) == group }
            if (keys.isNotEmpty()) {
                col.addView(label(group + " SETTINGS", 12f, accent).apply {
                    setPadding(dp(2), dp(10), 0, dp(5))
                })
                addSettingRows(col, keys)
            }
        }
    }

    private fun addSettingRows(parent: LinearLayout, keys: List<String>) {
        keys.forEach { key ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(9), dp(7), dp(5), dp(7))
                setBackgroundColor(panel)
            }
            val value = config[key] ?: "Connect to load"
            row.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(label(key.replace('_', ' ').uppercase(Locale.US), 11f))
                addView(label(value, 11f, muted))
            }, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(makeButton("CHANGE", bg, accent).apply {
                setOnClickListener { chooseSetting(key) }
            })
            parent.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) })
        }
    }

    private fun showSettings() {
        val col = column()
        col.addView(label("CAMERA SETTINGS", 17f))
        col.addView(label("All settings reported by the camera are listed below. Options are queried when you edit a setting.", 11f, muted))
        col.addView(makeButton("REFRESH SETTINGS", accent, Color.BLACK).apply { setOnClickListener { loadSettings() } })
        config.keys.forEach { key ->
            val value = config[key] ?: return@forEach
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(9), dp(7), dp(5), dp(7))
                setBackgroundColor(panel)
            }
            row.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(label(key.replace('_', ' '), 12f))
                addView(label(value, 11f, muted))
            }, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(makeButton("EDIT", bg, accent).apply { setOnClickListener { chooseSetting(key) } })
            col.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) })
        }
        if (config.isEmpty()) col.addView(label("Connect to camera, then refresh settings.", 12f, muted))
    }

    private fun switchCameraMode(targetTab: String) {
        if (!cameraConnected) return
        worker.execute {
            try {
                if (recording) {
                    runOnUiThread { Toast.makeText(this, "Stop recording before changing camera mode.", Toast.LENGTH_SHORT).show() }
                    return@execute
                }
                val targetMode = if (targetTab == "PHOTO") "capture" else "record"
                setMode(targetMode, session())
                log("Camera mode switched to " + targetMode)
            } catch (e: Exception) {
                log("Mode switch failed: " + e.message)
                setStatus("MODE SWITCH FAILED")
            }
        }
    }

    private fun connectCamera() {
        worker.execute {
            try {
                setStatus("CONNECTING…")
                val s = session()
                setMode(if (tab == "PHOTO") "capture" else "record", s)
                val ack = command(s, JSONObject().put("msg_id", 259).put("param", "none_force"), 259)
                if (ack.optInt("rval", -1) != 0) error("Viewfinder rejected: " + ack)
                cameraConnected = true
                runOnUiThread { connectButton.visibility = View.GONE }
                setStatus("●  CONNECTED  ·  LIVE VIEW")
                log("Live view command accepted.")
                runOnUiThread { startPreview() }
                readSettings()
                readBattery()
            } catch (e: Exception) {
                log("Connection failed: " + e.message)
                runOnUiThread { connectButton.visibility = View.VISIBLE }
                setStatus("●  CONNECTION FAILED  ·  TAP CONNECT TO RETRY")
            }
        }
    }

    private fun session(): Socket {
        val existing = socket
        // isConnected remains true even after the remote camera has silently dropped
        // the connection. Failed reads/writes below invalidate this cached session.
        if (existing != null && existing.isConnected && !existing.isClosed && token != null) return existing
        closeSocket()
        val s = Socket()
        socket = s
        try {
            s.connect(InetSocketAddress(host, 7878), 6000)
            s.soTimeout = 8000
            s.keepAlive = true
            send(s, JSONObject().put("msg_id", 257).put("token", 0))
            val reply = receive(s, 257)
            if (reply.optInt("rval", -1) != 0) error("Token request rejected: " + reply)
            val newToken = reply.optInt("param", -1)
            if (newToken == -1) error("Camera did not return a token")
            token = newToken
            streamUrl = reply.optString("rtsp", "rtsp://" + host + ":554/live")
            log("Authenticated " + reply.optString("model", "YI camera"))
            return s
        } catch (e: Exception) {
            closeSocket(s)
            throw e
        }
    }

    private fun send(s: Socket, obj: JSONObject) {
        try {
            s.getOutputStream().apply {
                write((obj.toString() + "\n").toByteArray(Charsets.UTF_8))
                flush()
            }
            log("TX " + obj.toString())
        } catch (e: Exception) {
            closeSocket(s)
            throw e
        }
    }

    private fun readObject(s: Socket): JSONObject {
        try {
            val input = s.getInputStream()
            val out = StringBuilder()
            var started = false
            var depth = 0
            var quote = false
            var escape = false
            while (true) {
                val n = input.read()
                if (n < 0) error("Camera closed control socket")
                val c = n.toChar()
                if (!started) {
                    if (c == '{') { started = true; depth = 1; out.append(c) }
                    continue
                }
                out.append(c)
                if (quote) {
                    if (escape) escape = false else if (c == '\\') escape = true else if (c == '"') quote = false
                    continue
                }
                when (c) {
                    '"' -> quote = true
                    '{' -> depth++
                    '}' -> if (--depth == 0) return JSONObject(out.toString())
                }
            }
        } catch (e: Exception) {
            // A timeout/EOF means this control session is no longer trustworthy.
            closeSocket(s)
            throw e
        }
    }

    private fun receive(s: Socket, id: Int): JSONObject {
        repeat(60) {
            val obj = readObject(s)
            if (obj.optInt("msg_id", -1) == id) { log("RX " + obj); return obj }
            event(obj)
        }
        error("No response for msg_id " + id)
    }

    private fun event(obj: JSONObject) {
        if (obj.optInt("msg_id", -1) != 7) { log("CAMERA " + obj); return }
        val type = obj.optString("type")
        val param = obj.optString("param")
        log("EVENT " + type + if (param.isNotEmpty()) " : " + param else "")
        when (type) {
            "battery", "adapter" -> runOnUiThread { battery.text = param + "%" }
            "photo_taken" -> { log("Saved photo: " + pathUrl(param)); if (tab == "GALLERY") scanGallery() }
            "vf_start" -> setStatus("●  CONNECTED  ·  LIVE VIEW")
            "vf_stop" -> setStatus("●  CAMERA CAPTURING…")
        }
    }

    private fun command(s: Socket, obj: JSONObject, id: Int): JSONObject {
        s.soTimeout = 8000
        obj.put("token", token)
        send(s, obj)
        return receive(s, id)
    }

    private fun setMode(mode: String, s: Socket) {
        val result = command(s, JSONObject().put("msg_id", 2).put("type", "system_mode").put("param", mode), 2)
        if (result.optInt("rval", -1) != 0) error("Mode change failed: " + result)
        log("Mode: " + mode)
    }

    private fun capturePhoto() {
        worker.execute {
            try {
                val s = session()
                setMode("capture", s)
                s.soTimeout = 30000
                send(s, JSONObject().put("msg_id", 769).put("token", token))
                log("Waiting for photo_taken event…")
                val end = System.currentTimeMillis() + 30000
                var saved = false
                while (System.currentTimeMillis() < end) {
                    val obj = readObject(s)
                    if (obj.optInt("msg_id", -1) == 7) {
                        event(obj)
                        if (obj.optString("type") == "photo_taken") { saved = true; break }
                    } else if (obj.optInt("msg_id", -1) == 769) {
                        log("Photo response " + obj)
                        if (obj.optInt("rval", -1) != 0) error("Camera rejected photo: " + obj)
                    } else log("Camera response " + obj)
                }
                if (!saved) error("No photo_taken event. Check SD card and available space.")
                setStatus("PHOTO SAVED TO CAMERA")
                runOnUiThread { Toast.makeText(this, "Photo captured", Toast.LENGTH_SHORT).show() }
            } catch (e: Exception) {
                log("PHOTO FAILED: " + e.message)
                setStatus("PHOTO CAPTURE FAILED")
            }
        }
    }

    private fun startRecording() {
        worker.execute {
            try {
                val s = session()
                setMode("record", s)
                val r = command(s, JSONObject().put("msg_id", 513), 513)
                if (r.optInt("rval", -1) != 0) error("Record start rejected: " + r)
                recording = true
                runOnUiThread { recButton.text = "■   STOP RECORDING"; recButton.setBackgroundColor(red) }
                log("Recording started.")
            } catch (e: Exception) { log("Start recording failed: " + e.message) }
        }
    }

    private fun stopRecording() {
        worker.execute {
            try {
                val r = command(session(), JSONObject().put("msg_id", 514), 514)
                if (r.optInt("rval", -1) != 0) error("Record stop rejected: " + r)
                recording = false
                runOnUiThread { recButton.text = "●   START RECORDING"; recButton.setBackgroundColor(Color.rgb(100, 35, 45)) }
                log("Recording stopped and saved.")
                if (tab == "GALLERY") scanGallery()
            } catch (e: Exception) { log("Stop recording failed: " + e.message) }
        }
    }

    private fun readSettings() {
        val r = command(session(), JSONObject().put("msg_id", 3), 3)
        val arr = r.optJSONArray("param") ?: JSONArray()
        synchronized(config) {
            config.clear()
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val keys = item.keys()
                while (keys.hasNext()) { val k = keys.next(); config[k] = item.optString(k) }
            }
        }
        log("Loaded " + config.size + " settings.")
        runOnUiThread { if (tab == "SETTINGS" || tab == "PHOTO" || tab == "VIDEO") showTab(tab) }
    }

    private fun loadSettings() {
        worker.execute {
            try { readSettings() } catch (e: Exception) { log("Settings error: " + e.message) }
        }
    }

    private fun chooseSetting(key: String) {
        worker.execute {
            try {
                val r = command(session(), JSONObject().put("msg_id", 9).put("param", key), 9)
                val options = r.optJSONArray("options") ?: JSONArray()
                val choices = (0 until options.length()).map { options.optString(it) }
                if (choices.isEmpty()) {
                    runOnUiThread { Toast.makeText(this, "No choices exposed for " + key, Toast.LENGTH_SHORT).show() }
                    return@execute
                }
                val current = config[key]
                runOnUiThread {
                    AlertDialog.Builder(this).setTitle(key.replace('_', ' '))
                        .setSingleChoiceItems(choices.toTypedArray(), choices.indexOf(current)) { dialog, which ->
                            dialog.dismiss()
                            saveSetting(key, choices[which])
                        }.setNegativeButton("Cancel", null).show()
                }
            } catch (e: Exception) { log("Options failed for " + key + ": " + e.message) }
        }
    }

    private fun saveSetting(key: String, value: String) {
        worker.execute {
            try {
                val r = command(session(), JSONObject().put("msg_id", 2).put("type", key).put("param", value), 2)
                if (r.optInt("rval", -1) != 0) error("Setting rejected: " + r)
                config[key] = value
                log("Updated " + key + " = " + value)
                runOnUiThread { showTab(tab); Toast.makeText(this, "Setting updated", Toast.LENGTH_SHORT).show() }
            } catch (e: Exception) { log("Setting failed: " + e.message) }
        }
    }

    private fun readBattery() {
        val r = command(session(), JSONObject().put("msg_id", 13), 13)
        val value = r.optString("param", "?")
        runOnUiThread { battery.text = value + "%" }
    }

    private fun setStatus(s: String) { runOnUiThread { status.text = s } }

    private fun startPreview() {
        if (player == null) {
            player = ExoPlayer.Builder(this).build().also { p ->
                p.addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(state: Int) {
                        if (state == Player.STATE_READY) setStatus("●  CONNECTED  ·  LIVE VIEW")
                    }
                    override fun onPlayerError(error: PlaybackException) {
                        log("Stream error: " + error.errorCodeName + " " + error.message)
                    }
                })
                preview.player = p
            }
        }
        player?.apply {
            stop(); clearMediaItems(); setMediaItem(MediaItem.fromUri(streamUrl)); prepare(); playWhenReady = true
        }
    }

    private fun showGallery() {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(label("CAMERA GALLERY", 16f), LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(makeButton("REFRESH", accent, Color.BLACK).apply { setOnClickListener { scanGallery() } })
        col.addView(top)
        col.addView(label("Tap a thumbnail to preview or download.", 11f, muted))
        col.addView(RecyclerView(this).apply {
            layoutManager = GridLayoutManager(this@MainActivity, 2)
            adapter = this@MainActivity.adapter
        }, LinearLayout.LayoutParams(-1, 0, 1f))
        body.addView(col, FrameLayout.LayoutParams(-1, -1))
        scanGallery()
    }

    private fun scanGallery() {
        // Prevent refresh taps or tab re-entry from creating competing HTTP requests.
        if (!galleryScanInProgress.compareAndSet(false, true)) {
            log("Gallery refresh already in progress…")
            return
        }
        log("Scanning YI camera folder: DCIM/100MEDIA…")
        mediaExecutor.execute {
            val dir = "http://" + host + "/DCIM/100MEDIA/"
            var lastError: String? = null
            var finalFiles: List<CameraMedia>? = null
            try {
                // Retry with a fresh, non-keep-alive HTTP connection. Some camera firmware
                // leaves old HTTP sockets open but stops serving subsequent requests on them.
                for (attempt in 1..3) {
                    try {
                        val response = Jsoup.connect(dir)
                            .userAgent("Mozilla/5.0 YI-Connect")
                            .header("Connection", "close")
                            .header("Cache-Control", "no-cache")
                            .header("Pragma", "no-cache")
                            .timeout(15000)
                            .followRedirects(true)
                            .ignoreHttpErrors(true)
                            .execute()
                        if (response.statusCode() !in 200..299) {
                            error("HTTP " + response.statusCode())
                        }
                        val doc = response.parse()
                        val files = linkedMapOf<String, CameraMedia>()
                        for (a in doc.select("a[href]")) {
                            val raw = a.attr("href").trim()
                            if (raw.isBlank() || raw == "../" || raw == "./" || raw.startsWith("?")) continue
                            val url = a.absUrl("href").ifBlank {
                                try { URL(URL(dir), raw).toString() } catch (_: Exception) { "" }
                            }
                            if (url.isBlank()) continue
                            val path = Uri.parse(url).path ?: continue
                            // Never include media outside the YI camera's 100MEDIA directory.
                            if (!path.startsWith("/DCIM/100MEDIA/")) continue
                            val name = path.substringAfterLast('/').ifBlank { a.text().trim() }
                            if (name.isBlank() || name == ".." || name == ".") continue
                            val lower = name.lowercase(Locale.US)
                            val image = lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png")
                            val video = lower.endsWith(".mp4") || lower.endsWith(".mov")
                            if (image || video) files[url] = CameraMedia(name, url, video)
                        }
                        val result = files.values.sortedByDescending { it.name }
                        if (result.isNotEmpty()) {
                            finalFiles = result
                            lastError = null
                            log("Gallery connected • attempt " + attempt + " • " + result.size + " files")
                            break
                        }
                        lastError = "Camera returned an empty 100MEDIA listing"
                        log("Empty YI folder response • retry " + attempt + "/3")
                    } catch (e: Exception) {
                        lastError = e.message ?: e.javaClass.simpleName
                        log("Gallery connection attempt " + attempt + "/3 failed: " + lastError)
                    }
                    if (attempt < 3) Thread.sleep(700L * attempt)
                }

                runOnUiThread {
                    val result = finalFiles
                    if (result != null) {
                        adapter.submit(result)
                        log("Found " + result.size + " YI media files in DCIM/100MEDIA.")
                    } else if (lastError == "Camera returned an empty 100MEDIA listing") {
                        // Empty is only reported after three fresh successful HTTP requests.
                        adapter.submit(emptyList())
                        log("YI camera folder responded but contains no supported media files.")
                        Toast.makeText(this, "No supported media found in YI DCIM/100MEDIA.", Toast.LENGTH_LONG).show()
                    } else {
                        // Preserve the last successful gallery contents on transient network failure.
                        log("Gallery connection unavailable after 3 attempts: " + (lastError ?: "unknown error"))
                        Toast.makeText(this, "Camera connection failed. Existing gallery items were kept; tap Refresh to retry.", Toast.LENGTH_LONG).show()
                    }
                }
            } catch (e: Exception) {
                log("Gallery scan interrupted: " + (e.message ?: e.javaClass.simpleName))
                runOnUiThread {
                    Toast.makeText(this, "Gallery scan interrupted. Try Refresh again.", Toast.LENGTH_SHORT).show()
                }
            } finally {
                galleryScanInProgress.set(false)
            }
        }
    }

    private fun openMedia(item: CameraMedia) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(8), dp(8), dp(8)) }
        box.addView(label(item.name, 12f))
        var mediaPlayer: ExoPlayer? = null
        if (item.video) {
            val pv = PlayerView(this).apply { useController = true; setBackgroundColor(Color.BLACK) }
            box.addView(pv, LinearLayout.LayoutParams(-1, dp(240)))
            mediaPlayer = ExoPlayer.Builder(this).build().also {
                pv.player = it
                it.setMediaItem(MediaItem.fromUri(item.url)); it.prepare(); it.playWhenReady = true
            }
        } else {
            val image = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER; setBackgroundColor(Color.BLACK) }
            box.addView(image, LinearLayout.LayoutParams(-1, dp(280)))
            var previewDialog: AlertDialog? = null
            val loading = ProgressDialog(this).apply {
                setTitle("Loading preview")
                setMessage("Fetching photo from the camera…")
                setCancelable(false)
                setButton(ProgressDialog.BUTTON_NEGATIVE, "Cancel") { d, _ ->
                    image.load(null)
                    previewDialog?.dismiss()
                    d.dismiss()
                }
            }
            image.load(item.url, imageLoader) {
                size(1200, 900)
                precision(coil.size.Precision.INEXACT)
                crossfade(false)
                memoryCacheKey(item.url)
                diskCachePolicy(CachePolicy.ENABLED)
                listener(
                    onStart = { loading.show() },
                    onSuccess = { _, _ -> loading.dismiss() },
                    onError = { _, result ->
                        loading.dismiss()
                        Toast.makeText(this@MainActivity, "Preview failed: " + (result.throwable.message ?: "camera unavailable"), Toast.LENGTH_LONG).show()
                    }
                )
            }
            val builder = AlertDialog.Builder(this).setView(box)
                .setPositiveButton("DOWNLOAD ORIGINAL", null).setNegativeButton("CLOSE", null)
            if (!item.video) builder.setNeutralButton("EDIT FILTER", null)
            val dialog = builder.create()
            previewDialog = dialog
            dialog.setOnShowListener {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                    download(item)
                    Toast.makeText(this, "Original download started", Toast.LENGTH_SHORT).show()
                }
                if (!item.video) dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                    loading.dismiss()
                    dialog.dismiss()
                    openPhotoEditor(item)
                }
            }
            dialog.setOnDismissListener { loading.dismiss(); image.load(null); mediaPlayer?.release() }
            dialog.show()
            return
        }
        val builder = AlertDialog.Builder(this).setView(box)
            .setPositiveButton("DOWNLOAD ORIGINAL", null).setNegativeButton("CLOSE", null)
        val dialog = builder.create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                download(item)
                Toast.makeText(this, "Original download started", Toast.LENGTH_SHORT).show()
            }
        }
        dialog.setOnDismissListener { mediaPlayer?.release() }
        dialog.show()
    }


    private val filterNames = listOf("Natural", "Warm", "Vintage", "Cinematic Teal", "Monochrome", "Moody")

    private fun openPhotoEditor(item: CameraMedia) {
        val loadId = ++editorLoadToken
        editorConnection?.disconnect()
        editorLoadTask?.cancel(true)
        log("Loading original photo for editing…")

        val progress = ProgressDialog(this).apply {
            setTitle("Opening photo")
            setMessage("Loading the original from your YI camera…")
            setCancelable(false)
            setButton(ProgressDialog.BUTTON_NEGATIVE, "Cancel") { dialog, _ ->
                editorLoadToken++
                editorConnection?.disconnect()
                editorLoadTask?.cancel(true)
                editorConnection = null
                log("Photo loading cancelled.")
                dialog.dismiss()
            }
            show()
        }
        editorProgressDialog?.dismiss()
        editorProgressDialog = progress

        editorLoadTask = mediaExecutor.submit {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(item.url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8000
                    readTimeout = 15000
                    instanceFollowRedirects = true
                    useCaches = true
                    setRequestProperty("Accept", "image/jpeg,image/*")
                }
                editorConnection = connection
                val code = connection.responseCode
                if (code !in 200..299) error("Camera returned HTTP $code")
                val mime = connection.contentType ?: ""
                if (mime.isNotBlank() && !mime.lowercase(Locale.US).startsWith("image/")) {
                    error("Camera returned an unexpected file type: $mime")
                }
                val original = connection.inputStream.use { input ->
                    BitmapFactory.decodeStream(input)
                } ?: error("Camera photo could not be decoded")
                if (loadId != editorLoadToken || Thread.currentThread().isInterrupted) {
                    original.recycle()
                    return@submit
                }
                runOnUiThread {
                    if (loadId != editorLoadToken || isFinishing) {
                        original.recycle()
                        return@runOnUiThread
                    }
                    if (editorProgressDialog === progress) editorProgressDialog = null
                    progress.dismiss()
                    showPhotoEditor(item, original)
                }
            } catch (e: Exception) {
                if (loadId == editorLoadToken && !Thread.currentThread().isInterrupted) {
                    log("Photo editor load failed: " + (e.message ?: e.javaClass.simpleName))
                    runOnUiThread {
                        if (editorProgressDialog === progress) editorProgressDialog = null
                        progress.dismiss()
                        Toast.makeText(this, "Photo load failed: " + (e.message ?: "Unknown error"), Toast.LENGTH_LONG).show()
                    }
                }
            } finally {
                connection?.disconnect()
                if (editorConnection === connection) editorConnection = null
            }
        }
    }

    private fun showPhotoEditor(item: CameraMedia, original: Bitmap) {
        var selected = "Natural"
        var intensity = 70
        var rotation = 0
        var exposure = 0f
        var contrast = 1f
        var saturation = 1f
        var warmth = 0f
        var tint = 0f
        var renderVersion = 0
        val basePreview = scaledForPreview(original, 1400)
        val image = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(Color.BLACK)
            setImageBitmap(basePreview)
        }
        val strengthLabel = label("Look strength  •  70%", 11f, muted)
        val controls = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun refreshPreview() {
            val version = ++renderVersion
            val snapshotRotation = rotation
            val snapshotPreset = selected
            val snapshotIntensity = intensity
            val adjustments = PhotoAdjustments(exposure, contrast, saturation, warmth, tint)
            mediaExecutor.execute {
                val rotated = rotateBitmap(basePreview, snapshotRotation)
                val result = applyPhotoFilter(rotated, snapshotPreset, snapshotIntensity, adjustments)
                if (rotated !== basePreview) rotated.recycle()
                runOnUiThread {
                    if (!isFinishing && version == renderVersion) image.setImageBitmap(result)
                    else result.recycle()
                }
            }
        }
        fun addAdjustment(caption: String, min: Int, max: Int, initial: Int, valueText: (Int) -> String, update: (Int) -> Unit) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val name = label(caption, 11f)
            val value = label(valueText(initial), 11f, accent).apply { gravity = Gravity.END }
            row.addView(name, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(value, LinearLayout.LayoutParams(dp(66), -2))
            controls.addView(row)
            val seek = SeekBar(this).apply {
                this.max = max - min
                progress = initial - min
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                        val v = progress + min
                        value.text = valueText(v)
                        update(v)
                    }
                    override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                    override fun onStopTrackingTouch(seekBar: SeekBar?) { refreshPreview() }
                })
            }
            controls.addView(seek)
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        content.addView(image, LinearLayout.LayoutParams(-1, dp(230)))
        content.addView(label("LOOKS", 10f, accent))
        val spinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, filterNames)
            onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
                override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                    selected = filterNames[position]
                    refreshPreview()
                }
            }
        }
        content.addView(spinner)
        content.addView(strengthLabel)
        val strength = SeekBar(this).apply {
            max = 100
            progress = intensity
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    intensity = progress
                    strengthLabel.text = "Look strength  •  $progress%"
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) { refreshPreview() }
            })
        }
        content.addView(strength)
        val rotateRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        rotateRow.addView(makeButton("↶  ROTATE LEFT", panel, white).apply {
            setOnClickListener { rotation = (rotation - 90 + 360) % 360; refreshPreview() }
        }, LinearLayout.LayoutParams(0, dp(40), 1f))
        rotateRow.addView(makeButton("ROTATE RIGHT  ↷", panel, white).apply {
            setOnClickListener { rotation = (rotation + 90) % 360; refreshPreview() }
        }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginStart = dp(8) })
        content.addView(rotateRow)
        content.addView(label("LIGHT & COLOUR", 10f, accent).apply { setPadding(0, dp(10), 0, dp(2)) })
        content.addView(controls)
        addAdjustment("Exposure", -20, 20, 0, { String.format(Locale.US, "%+.1f", it / 10f) }) { exposure = it / 10f }
        addAdjustment("Contrast", 50, 150, 100, { "${it}%" }) { contrast = it / 100f }
        addAdjustment("Saturation", 0, 200, 100, { "${it}%" }) { saturation = it / 100f }
        addAdjustment("Warmth", -100, 100, 0, { "${it}" }) { warmth = it / 100f }
        addAdjustment("Tint", -100, 100, 0, { "${it}" }) { tint = it / 100f }
        content.addView(label("Your original camera photo is never changed. Export saves a separate full-resolution JPEG.", 10f, muted)
            .apply { setPadding(0, dp(8), 0, 0) })
        val scroll = ScrollView(this).apply { isFillViewport = true; addView(content) }
        val dialog = AlertDialog.Builder(this).setTitle(item.name).setView(scroll)
            .setPositiveButton("EXPORT EDITED PHOTO", null).setNegativeButton("CLOSE", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val chosen = selected
                val amount = intensity
                val angle = rotation
                val adjustments = PhotoAdjustments(exposure, contrast, saturation, warmth, tint)
                val exportButton = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                exportButton.isEnabled = false
                exportButton.text = "EXPORTING…"
                mediaExecutor.execute {
                    var rotated: Bitmap? = null
                    var output: Bitmap? = null
                    try {
                        rotated = rotateBitmap(original, angle)
                        output = applyPhotoFilter(rotated, chosen, amount, adjustments)
                        val uri = saveFilteredPhoto(item.name, output, chosen + "_edited")
                        runOnUiThread {
                            if (!isFinishing) {
                                Toast.makeText(this, "Edited photo saved to Pictures / YI Connect", Toast.LENGTH_LONG).show()
                                dialog.dismiss()
                            }
                        }
                        log("Edited photo exported: " + uri)
                    } catch (e: Exception) {
                        log("Photo export failed: " + e.message)
                        runOnUiThread {
                            if (!isFinishing) {
                                exportButton.isEnabled = true
                                exportButton.text = "EXPORT EDITED PHOTO"
                                Toast.makeText(this, "Export failed: " + e.message, Toast.LENGTH_LONG).show()
                            }
                        }
                    } finally {
                        output?.recycle()
                        if (rotated !== original) rotated?.recycle()
                    }
                }
            }
        }
        dialog.setOnDismissListener { renderVersion++ }
        dialog.show()
        dialog.window?.setLayout((resources.displayMetrics.widthPixels * 0.94f).toInt(), (resources.displayMetrics.heightPixels * 0.88f).toInt())
        refreshPreview()
    }

    private fun rotateBitmap(source: Bitmap, degrees: Int): Bitmap {
        if (degrees % 360 == 0) return source
        val matrix = android.graphics.Matrix().apply { postRotate(degrees.toFloat()) }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }

    private fun scaledForPreview(source: Bitmap, maxWidth: Int): Bitmap {
        if (source.width <= maxWidth) return source
        val h = (source.height.toFloat() * maxWidth / source.width).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, maxWidth, h, true)
    }

    private fun renderPhotoPreview(source: Bitmap, target: ImageView, preset: String, amount: Int) {
        mediaExecutor.execute {
            val result = applyPhotoFilter(source, preset, amount)
            runOnUiThread { if (!isFinishing) target.setImageBitmap(result) }
        }
    }

    private data class PhotoAdjustments(
        val exposure: Float = 0f,
        val contrast: Float = 1f,
        val saturation: Float = 1f,
        val warmth: Float = 0f,
        val tint: Float = 0f
    )

    private fun applyPhotoFilter(
        source: Bitmap,
        preset: String,
        amount: Int,
        adjustments: PhotoAdjustments = PhotoAdjustments()
    ): Bitmap {
        val t = amount.coerceIn(0, 100) / 100f
        val presetSaturation = when (preset) {
            "Monochrome" -> 0f
            "Vintage" -> 0.72f
            "Cinematic Teal" -> 0.82f
            "Moody" -> 0.68f
            else -> 1f
        }
        val presetContrast = when (preset) {
            "Vintage" -> 0.94f
            "Cinematic Teal" -> 1.08f
            "Moody" -> 1.14f
            else -> 1f
        }
        val presetWarmth = when (preset) {
            "Warm" -> 0.12f
            "Vintage" -> 0.16f
            "Cinematic Teal" -> -0.08f
            "Moody" -> -0.06f
            else -> 0f
        } * t
        val sat = (1f + (presetSaturation - 1f) * t) * adjustments.saturation
        val c = (1f + (presetContrast - 1f) * t) * adjustments.contrast
        val brightness = (Math.pow(2.0, adjustments.exposure.toDouble()).toFloat() - 1f) * 128f
        val warm = (presetWarmth + adjustments.warmth * 0.28f) * 255f
        val greenMagenta = adjustments.tint * 34f
        val translate = 128f * (1f - c) + brightness
        val matrix = ColorMatrix().apply { setSaturation(sat.coerceIn(0f, 2.5f)) }
        val tone = ColorMatrix(floatArrayOf(
            c, 0f, 0f, 0f, translate + warm - greenMagenta * 0.35f,
            0f, c, 0f, 0f, translate + greenMagenta,
            0f, 0f, c, 0f, translate - warm - greenMagenta * 0.35f,
            0f, 0f, 0f, 1f, 0f
        ))
        matrix.postConcat(tone)
        val output = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        Canvas(output).drawBitmap(source, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(matrix)
        })
        return output
    }

    private fun saveFilteredPhoto(originalName: String, bitmap: Bitmap, preset: String): Uri {
        val base = originalName.substringBeforeLast('.', originalName)
        val safePreset = preset.lowercase(Locale.US).replace(' ', '_')
        val filename = base + "_yi_" + safePreset + "_" + System.currentTimeMillis() + ".jpg"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, filename)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/YI Connect")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("Could not create output image")
        try {
            contentResolver.openOutputStream(uri)?.use { stream ->
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 96, stream)) error("JPEG encoding failed")
            } ?: error("Could not open output image")
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                contentResolver.update(uri, done, null, null)
            }
            return uri
        } catch (e: Exception) {
            contentResolver.delete(uri, null, null)
            throw e
        }
    }

    private fun download(item: CameraMedia) {
        try {
            val folder = if (item.video) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
            val req = DownloadManager.Request(Uri.parse(item.url))
                .setTitle(item.name)
                .setDescription("From YI 4K camera")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setAllowedOverMetered(true)
                .setDestinationInExternalPublicDir(folder, "YI Connect/" + item.name)
            (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
        } catch (e: Exception) { log("Download error: " + e.message) }
    }

    private fun pathUrl(path: String): String =
        "http://" + host + "/" + path.substringAfter("/tmp/fuse_d/").trimStart('/')

    private fun closeSocket(expected: Socket? = null) {
        // Do not let a late failure from an old socket tear down a newer session.
        if (expected != null && socket !== expected) {
            try { expected.close() } catch (_: Exception) {}
            return
        }
        val current = socket
        try { current?.close() } catch (_: Exception) {}
        socket = null
        token = null
        cameraConnected = false
    }

    override fun onStop() {
        player?.pause()
        super.onStop()
    }

    override fun onDestroy() {
        try { preview.player = null } catch (_: Exception) {}
        player?.release()
        editorLoadToken++
        editorConnection?.disconnect()
        editorLoadTask?.cancel(true)
        editorProgressDialog?.dismiss()
        closeSocket()
        worker.shutdownNow()
        mediaExecutor.shutdownNow()
        super.onDestroy()
    }

    private inner class MediaAdapter : RecyclerView.Adapter<MediaAdapter.Holder>() {
        private val items = mutableListOf<CameraMedia>()
        private val posters = hashMapOf<String, Bitmap>()

        inner class Holder(val root: LinearLayout, val image: ImageView, val caption: TextView) :
            RecyclerView.ViewHolder(root)

        override fun onCreateViewHolder(parent: ViewGroup, type: Int): Holder {
            val root = LinearLayout(parent.context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(4), dp(4), dp(4), dp(7))
                setBackgroundColor(panel)
            }
            val image = ImageView(parent.context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setBackgroundColor(Color.rgb(42, 52, 64))
            }
            root.addView(image, LinearLayout.LayoutParams(-1, dp(125)))
            val caption = TextView(parent.context).apply {
                textSize = 10f
                setTextColor(white)
                maxLines = 2
                setPadding(dp(4), dp(4), dp(4), dp(2))
            }
            root.addView(caption)
            return Holder(root, image, caption)
        }

        override fun getItemCount() = items.size

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val item = items[position]
            holder.caption.text = (if (item.video) "▶  " else "▣  ") + item.name
            if (item.video) {
                val poster = posters[item.url]
                if (poster != null) holder.image.setImageBitmap(poster)
                else { holder.image.setImageDrawable(null); holder.image.setBackgroundColor(Color.rgb(42, 52, 64)) }
            } else holder.image.load(item.url, imageLoader) {
                size(360, 260)
                precision(coil.size.Precision.INEXACT)
                crossfade(false)
                memoryCacheKey(item.url)
                diskCachePolicy(CachePolicy.ENABLED)
            }
            holder.root.setOnClickListener { openMedia(item) }
        }

        fun submit(list: List<CameraMedia>) {
            items.clear()
            items.addAll(list)
            // Do not fetch video frames over the camera Wi-Fi for every row.
            // That serial network work made photo editing and gallery browsing stall.
            posters.clear()
            notifyDataSetChanged()
        }
    }
}
