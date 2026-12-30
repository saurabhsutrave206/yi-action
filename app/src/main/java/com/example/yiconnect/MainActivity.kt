package com.example.yiconnect

import android.app.Activity
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var output: TextView
    private val host = "192.168.42.1"
    private val port = 7878

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 32, 28, 24)
        }
        layout.addView(TextView(this).apply {
            text = "YI Connect — Diagnostic 0.1"
            textSize = 22f
        })
        layout.addView(TextView(this).apply {
            text = "Camera: YI 4K • Firmware: 1.10.9 build 2748r\nPhone target: Pixel 9a"
            textSize = 14f
            setPadding(0, 14, 0, 18)
        })
        layout.addView(Button(this).apply {
            text = "Test camera control connection"
            setOnClickListener { testTcp() }
        })
        layout.addView(Button(this).apply {
            text = "Send token request (experimental)"
            setOnClickListener { sendTokenProbe() }
        })
        layout.addView(Button(this).apply {
            text = "Clear log"
            setOnClickListener { output.text = "Diagnostic log cleared." }
        })
        output = TextView(this).apply {
            textSize = 13f
            setTextIsSelectable(true)
            text = "Ready. Connect the phone to the YI camera Wi-Fi first."
        }
        layout.addView(ScrollView(this).apply { addView(output) },
            LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(layout)
    }

    private fun log(message: String) {
        runOnUiThread {
            val stamp = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
            output.append("\n[$stamp] $message")
        }
    }

    private fun testTcp() {
        executor.execute {
            log("Connecting to $host:$port ...")
            try {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(host, port), 4000)
                    socket.soTimeout = 2500
                    log("TCP connection succeeded.")
                    log("Remote: ${socket.inetAddress.hostAddress}:${socket.port}")
                    log("No camera command was sent.")
                }
            } catch (e: Exception) {
                log("TCP connection failed: ${e.javaClass.simpleName}: ${e.message}")
            }
        }
    }

    // Exploratory only: protocol framing/terminator must be confirmed against this firmware.
    private fun sendTokenProbe() {
        executor.execute {
            log("Opening TCP connection for experimental token probe ...")
            try {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(host, port), 4000)
                    socket.soTimeout = 3000
                    val request = "{\"msg_id\":257,\"token\":0}\n"
                    socket.getOutputStream().write(request.toByteArray(StandardCharsets.UTF_8))
                    socket.getOutputStream().flush()
                    log("Sent JSON token probe with newline terminator.")
                    val buffer = ByteArray(4096)
                    val count = socket.getInputStream().read(buffer)
                    if (count > 0) {
                        val response = String(buffer, 0, count, StandardCharsets.UTF_8)
                        log("Raw response ($count bytes):")
                        log(response)
                    } else {
                        log("No response before connection closed.")
                    }
                }
            } catch (e: Exception) {
                log("Probe failed: ${e.javaClass.simpleName}: ${e.message}")
            }
        }
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }
}
