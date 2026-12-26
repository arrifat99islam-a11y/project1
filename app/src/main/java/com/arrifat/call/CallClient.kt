package com.arrifat.call

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.util.concurrent.TimeUnit

/**
 * Talks to the relay server. Video is only sent and shown while both people
 * have accepted a call (inCall == true). Nothing is sent before that.
 */
object CallClient {
    private const val FRAME_TAG: Byte = 1
    private val http = OkHttpClient.Builder().pingInterval(15, TimeUnit.SECONDS).build()
    private var socket: WebSocket? = null

    val status = MutableStateFlow("Not connected")
    val connected = MutableStateFlow(false)
    val peerHere = MutableStateFlow(false)
    val incomingCall = MutableStateFlow(false)
    val outgoingCall = MutableStateFlow(false)
    val inCall = MutableStateFlow(false)
    val peerCamera = MutableStateFlow(false)
    val localCamera = MutableStateFlow(false)
    val localFrame = MutableStateFlow<ImageBitmap?>(null)
    val remoteFrame = MutableStateFlow<ImageBitmap?>(null)

    fun connect(room: String) {
        disconnect()
        status.value = "Connecting…"
        val url = "${BuildConfig.RELAY_URL}/ws"
        socket = http.newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send("JOIN|$room|${BuildConfig.RELAY_TOKEN}")
                connected.value = true
                status.value = "Connected. Waiting for the other person."
            }

            override fun onMessage(webSocket: WebSocket, text: String) = onText(text)

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) = onBinary(bytes)

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (webSocket === socket) resetAll("Disconnected")
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (webSocket === socket) resetAll("Connection failed: ${t.message}")
            }
        })
    }

    fun disconnect() {
        socket?.close(1000, "bye")
        socket = null
        resetAll("Not connected")
    }

    fun requestCall() {
        if (!peerHere.value || outgoingCall.value) return
        outgoingCall.value = true
        status.value = "Calling…"
        send("CALL_REQUEST")
    }

    fun acceptCall() {
        incomingCall.value = false
        inCall.value = true
        status.value = "In call"
        send("CALL_ACCEPT")
    }

    fun declineCall() {
        incomingCall.value = false
        status.value = "Call declined"
        send("CALL_DECLINE")
    }

    fun endCall() {
        endLocal("Call ended")
        send("END_CALL")
    }

    fun setCamera(on: Boolean) {
        localCamera.value = on
        if (!on) localFrame.value = null
        send(if (on) "CAMERA_ON" else "CAMERA_OFF")
    }

    fun sendFrame(jpeg: ByteArray) {
        if (!inCall.value) return
        val out = ByteArray(jpeg.size + 1)
        out[0] = FRAME_TAG
        System.arraycopy(jpeg, 0, out, 1, jpeg.size)
        socket?.send(out.toByteString())
    }

    private fun send(text: String) {
        socket?.send(text)
    }

    private fun onText(text: String) {
        when (text) {
            "PEER_JOINED" -> {
                peerHere.value = true
                status.value = "The other person is here."
            }
            "PEER_LEFT" -> {
                peerHere.value = false
                endLocal("The other person left")
            }
            "CALL_REQUEST" -> {
                incomingCall.value = true
                status.value = "Incoming call"
            }
            "CALL_ACCEPT" -> {
                outgoingCall.value = false
                inCall.value = true
                status.value = "In call"
            }
            "CALL_DECLINE" -> {
                outgoingCall.value = false
                status.value = "Call declined"
            }
            "END_CALL" -> endLocal("The other person ended the call")
            "CAMERA_ON" -> peerCamera.value = true
            "CAMERA_OFF" -> {
                peerCamera.value = false
                remoteFrame.value = null
            }
        }
    }

    private fun onBinary(bytes: ByteString) {
        if (!inCall.value) return
        val data = bytes.toByteArray()
        if (data.size < 2 || data[0] != FRAME_TAG) return
        val bmp = BitmapFactory.decodeByteArray(data, 1, data.size - 1) ?: return
        remoteFrame.value = bmp.asImageBitmap()
    }

    private fun endLocal(message: String) {
        inCall.value = false
        incomingCall.value = false
        outgoingCall.value = false
        peerCamera.value = false
        remoteFrame.value = null
        status.value = message
    }

    private fun resetAll(message: String) {
        endLocal(message)
        connected.value = false
        peerHere.value = false
        localCamera.value = false
        localFrame.value = null
    }
}
