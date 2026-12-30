package com.example.yiconnect

import android.app.*
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.view.*
import android.widget.*
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.load
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.InetSocketAddress
import java.net.Socket
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

data class CameraMedia(val name: String, val url: String, val video: Boolean)

class MainActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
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
    private lateinit var adapter: MediaAdapter
    private val config = linkedMapOf<String, String>()
    private var recording = false
    private var tab = "PHOTO"

    private val bg = Color.rgb(13, 17, 23)
    private val panel = Color.rgb(27, 36, 47)
    private val accent = Color.rgb(0, 200, 165)
    private val white = Color.rgb(240, 244, 248)
    private val muted = Color.rgb(150, 163, 178)
    private val red = Color.rgb(175, 48, 57)

    private val photoKeys = listOf("photo_size", "photo_quality", "meter_mode", "photo_stamp",
        "photo_iso", "iso_min", "iso_max", "photo_wb", "white_balance", "wb", "ev", "ev_compensation", "shutter")
    private val videoKeys = listOf("video_resolution", "video_quality", "video_standard", "video_stamp", "auto_low_light",
        "video_iso", "iso", "iso_max", "video_wb", "white_balance", "wb", "ev", "ev_compensation",
        "eis", "video_eis", "fov", "video_fov")
    private val editable = listOf("video_resolution", "video_quality", "video_standard", "video_stamp",
        "photo_size", "photo_quality", "photo_stamp", "meter_mode", "auto_low_light",
        "video_rotate", "capture_mode", "timelapse_video", "timelapse_photo",
        "precise_selftime", "burst_capture_number", "loop_record",\n        "photo_iso", "video_iso", "iso", "iso_min", "iso_max", "photo_wb", "video_wb",\n        "white_balance", "wb", "ev", "ev_compensation", "eis", "video_eis", "fov", "video_fov", "shutter")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        log("Ready. Connect your phone to the YI camera Wi-Fi.")
    }

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun label(s: String, size: Float = 13f, color: Int = white) =
        TextView(this).apply { text = s; textSize = size; setTextColor(color) }

    private fun makeButton(s: String, color: Int = panel, fg: Int = white) =
        Button(this).apply {
            text = s
            textSize = 11f
            isAllCaps = false
            setTextColor(fg)
            setBackgroundColor(color)
            minHeight = dp(42)
            setPadding(dp(5), 0, dp(5), 0)
        }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(8))
            setBackgroundColor(bg)
        }
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(label("YI CONNECT", 21f).apply { typeface = android.graphics.Typeface.DEFAULT_BOLD },
            LinearLayout.LayoutParams(0, -2, 1f))
        battery = label("--%", 13f, accent)
        head.addView(battery)
        root.addView(head)
        status = label("NOT CONNECTED • Join camera Wi-Fi", 11f, muted)
        status.setPadding(0, dp(6), 0, dp(8))
        root.addView(status)

        preview = PlayerView(this).apply { useController = false; setBackgroundColor(Color.BLACK) }
        root.addView(preview, LinearLayout.LayoutParams(-1, dp(205)))
        root.addView(makeButton("CONNECT CAMERA  /  LIVE VIEW", accent, Color.BLACK).apply {
            setOnClickListener { connectCamera() }
        })

        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(7), 0, dp(7)) }
        listOf("PHOTO", "VIDEO", "GALLERY", "SETTINGS").forEach { name ->
            tabs.addView(makeButton(name).apply {
                textSize = 10f
                setOnClickListener { showTab(name) }
            }, LinearLayout.LayoutParams(0, dp(42), 1f).apply { if (name != "PHOTO") marginStart = dp(4) })
        }
        root.addView(tabs)
        body = FrameLayout(this)
        root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        logView = label("Camera log", 10f, muted)
        logView.maxLines = 2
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
        body.removeAllViews()
        preview.visibility = if (name == "PHOTO" || name == "VIDEO") View.VISIBLE else View.GONE
        when (name) {
            "PHOTO" -> showMode("PHOTO", photoKeys)
            "VIDEO" -> showMode("VIDEO", videoKeys)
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

    private fun showMode(mode: String, keys: List<String>) {
        val col = column()
        col.addView(label(if (mode == "PHOTO") "PHOTO MODE" else "VIDEO MODE", 17f))
        col.addView(label("Live preview • Camera SD card storage", 11f, muted))
        val modeKeys = (keys + config.keys.filter { key ->
            val k = key.lowercase(Locale.US)
            if (mode == "PHOTO") {
                k.contains("iso") || k.contains("white_balance") || k == "wb" ||
                    k == "ev" || k.contains("exposure") || k.contains("shutter")
            } else {
                k.contains("iso") || k.contains("white_balance") || k == "wb" ||
                    k == "ev" || k.contains("exposure") || k.contains("eis") || k.contains("fov")
            }
        }).distinct().filter { config.containsKey(it) }
        addSettingRows(col, modeKeys)
        if (mode == "PHOTO") {
            col.addView(makeButton("●   CAPTURE PHOTO", accent, Color.BLACK).apply {
                textSize = 17f
                setOnClickListener { capturePhoto() }
            }, LinearLayout.LayoutParams(-1, dp(72)).apply { topMargin = dp(12) })
            col.addView(label("The photo is saved to the camera microSD card.", 11f, muted))
        } else {
            recButton = makeButton(if (recording) "■   STOP RECORDING" else "●   START RECORDING",
                if (recording) red else Color.rgb(100, 35, 45), white).apply {
                textSize = 16f
                setOnClickListener { if (recording) stopRecording() else startRecording() }
            }
            col.addView(recButton, LinearLayout.LayoutParams(-1, dp(70)).apply { topMargin = dp(12) })
            col.addView(label("Video is saved to the camera microSD card.", 11f, muted))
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
        col.addView(label("Values and available choices are read from the camera.", 11f, muted))
        col.addView(makeButton("REFRESH SETTINGS", accent, Color.BLACK).apply { setOnClickListener { loadSettings() } })
        (editable + config.keys).distinct().forEach { key ->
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

    private fun connectCamera() {
        worker.execute {
            try {
                setStatus("CONNECTING…")
                val s = session()
                setMode("record", s)
                val ack = command(s, JSONObject().put("msg_id", 259).put("param", "none_force"), 259)
                if (ack.optInt("rval", -1) != 0) error("Viewfinder rejected: " + ack)
                setStatus("CONNECTED • LIVE VIEW")
                log("Live view command accepted.")
                runOnUiThread { startPreview() }
                readSettings()
                readBattery()
            } catch (e: Exception) {
                log("Connection failed: " + e.message)
                setStatus("CONNECTION FAILED")
            }
        }
    }

    private fun session(): Socket {
        val existing = socket
        if (existing != null && existing.isConnected && !existing.isClosed && token != null) return existing
        closeSocket()
        val s = Socket()
        s.connect(InetSocketAddress(host, 7878), 6000)
        s.soTimeout = 8000
        s.keepAlive = true
        send(s, JSONObject().put("msg_id", 257).put("token", 0))
        val reply = receive(s, 257)
        if (reply.optInt("rval", -1) != 0) error("Token request rejected: " + reply)
        token = reply.optInt("param", -1)
        if (token == -1) error("Camera did not return a token")
        streamUrl = reply.optString("rtsp", "rtsp://" + host + ":554/live")
        socket = s
        log("Authenticated " + reply.optString("model", "YI camera"))
        return s
    }

    private fun send(s: Socket, obj: JSONObject) {
        s.getOutputStream().apply {
            write((obj.toString() + "\n").toByteArray(Charsets.UTF_8))
            flush()
        }
        log("TX " + obj.toString())
    }

    private fun readObject(s: Socket): JSONObject {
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
            "vf_start" -> setStatus("CONNECTED • LIVE VIEW")
            "vf_stop" -> setStatus("CAMERA CAPTURING…")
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
                        if (state == Player.STATE_READY) setStatus("CONNECTED • LIVE VIEW")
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
        log("Scanning camera DCIM folder…")
        worker.execute {
            try {
                val files = linkedMapOf<String, CameraMedia>()
                val queue = ArrayDeque<Pair<String, Int>>()
                val seen = hashSetOf<String>()
                queue.add(Pair("http://" + host + "/DCIM/", 0))
                while (queue.isNotEmpty() && seen.size < 70) {
                    val pair = queue.removeFirst()
                    val dir = pair.first
                    val depth = pair.second
                    if (!seen.add(dir) || depth > 4) continue
                    val doc = try { Jsoup.connect(dir).timeout(8000).get() } catch (_: Exception) { continue }
                    for (a in doc.select("a[href]")) {
                        val url = a.absUrl("href")
                        val path = Uri.parse(url).path ?: ""
                        val name = path.substringAfterLast('/')
                        if (name.isBlank() || name == "..") continue
                        val lower = name.lowercase(Locale.US)
                        val image = lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png")
                        val video = lower.endsWith(".mp4") || lower.endsWith(".mov")
                        if (image || video) files[url] = CameraMedia(name, url, video)
                        else if (url.endsWith("/") && depth < 4 && path.contains("/DCIM/")) queue.add(Pair(url, depth + 1))
                    }
                }
                val result = files.values.sortedByDescending { it.name }
                runOnUiThread {
                    adapter.submit(result)
                    log("Found " + result.size + " media files.")
                }
            } catch (e: Exception) { log("Gallery scan error: " + e.message) }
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
            image.load(item.url) { crossfade(true) }
        }
        val dialog = AlertDialog.Builder(this).setView(box)
            .setPositiveButton("DOWNLOAD TO PHONE", null).setNegativeButton("CLOSE", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                download(item)
                Toast.makeText(this, "Download started", Toast.LENGTH_SHORT).show()
            }
        }
        dialog.setOnDismissListener { mediaPlayer?.release() }
        dialog.show()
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

    private fun closeSocket() {
        try { socket?.close() } catch (_: Exception) {}
        socket = null
        token = null
    }

    override fun onStop() {
        player?.pause()
        super.onStop()
    }

    override fun onDestroy() {
        try { preview.player = null } catch (_: Exception) {}
        player?.release()
        closeSocket()
        worker.shutdownNow()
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
            } else holder.image.load(item.url) { crossfade(true) }
            holder.root.setOnClickListener { openMedia(item) }
        }

        fun submit(list: List<CameraMedia>) {
            items.clear()
            items.addAll(list)
            notifyDataSetChanged()
            list.filter { it.video }.take(20).forEach { item ->
                if (posters.containsKey(item.url)) return@forEach
                worker.execute {
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(item.url, emptyMap())
                        val bitmap = retriever.getFrameAtTime(1000000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        if (bitmap != null) {
                            posters[item.url] = bitmap
                            runOnUiThread { notifyDataSetChanged() }
                        }
                    } catch (_: Exception) {
                    } finally { try { retriever.release() } catch (_: Exception) {} }
                }
            }
        }
    }
}
