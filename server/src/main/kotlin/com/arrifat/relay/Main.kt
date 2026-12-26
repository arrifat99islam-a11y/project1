package com.arrifat.relay

import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.WebSocketSession
import io.ktor.websocket.close
import io.ktor.websocket.readText
import java.util.concurrent.ConcurrentHashMap

// Text messages the server relays between the two people in a room. Anything else is dropped.
// Binary frames (video) are relayed as they are.
private val RELAYED_TEXT = setOf(
    "CALL_REQUEST", "CALL_ACCEPT", "CALL_DECLINE", "END_CALL", "CAMERA_ON", "CAMERA_OFF"
)

private class Room {
    // A room holds at most two people.
    val members = mutableListOf<WebSocketSession>()
}

fun main() {
    val token = System.getenv("RELAY_TOKEN") ?: error("RELAY_TOKEN is not set")
    val port = System.getenv("PORT")?.toIntOrNull() ?: 8080
    val rooms = ConcurrentHashMap<String, Room>()

    embeddedServer(Netty, port = port) {
        install(WebSockets) {
            pingPeriodMillis = 15_000L
            timeoutMillis = 30_000L
            maxFrameSize = 512L * 1024L
        }
        routing {
            get("/") { call.respondText("relay ok") }

            webSocket("/ws") {
                // The first message must be: JOIN|<room>|<token>
                val first = (incoming.receive() as? Frame.Text)?.readText().orEmpty()
                val parts = first.split("|")
                if (parts.size != 3 || parts[0] != "JOIN" || parts[2] != token || parts[1].length < 8) {
                    close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "rejected"))
                    return@webSocket
                }
                val roomId = parts[1]

                val session: WebSocketSession = this
                val room = rooms.computeIfAbsent(roomId) { Room() }
                val joined = synchronized(room) {
                    if (room.members.size >= 2) false else {
                        room.members.add(session)
                        true
                    }
                }
                if (!joined) {
                    close(CloseReason(CloseReason.Codes.TRY_AGAIN_LATER, "room full"))
                    return@webSocket
                }

                val others = synchronized(room) { room.members.filter { it !== session } }
                others.forEach { it.send(Frame.Text("PEER_JOINED")) }
                if (others.isNotEmpty()) send(Frame.Text("PEER_JOINED"))

                try {
                    for (frame in incoming) {
                        val peers = synchronized(room) { room.members.filter { it !== session } }
                        when (frame) {
                            is Frame.Binary -> peers.forEach { it.send(frame.copy()) }
                            is Frame.Text -> {
                                val msg = frame.readText()
                                if (msg in RELAYED_TEXT) peers.forEach { it.send(Frame.Text(msg)) }
                            }
                            else -> Unit
                        }
                    }
                } finally {
                    val remaining = synchronized(room) {
                        room.members.remove(session)
                        room.members.toList()
                    }
                    remaining.forEach { runCatching { it.send(Frame.Text("PEER_LEFT")) } }
                    synchronized(room) {
                        if (room.members.isEmpty()) rooms.remove(roomId, room)
                    }
                }
            }
        }
    }.start(wait = true)
}
