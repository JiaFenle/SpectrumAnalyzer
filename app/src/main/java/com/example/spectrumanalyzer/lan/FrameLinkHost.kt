package com.example.spectrumanalyzer.lan

import com.example.spectrumanalyzer.dsp.SpectrumFrame
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.InputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * Main-device side of the LAN link: answers UDP discovery probes and accepts
 * TCP frame streams from slave devices.
 *
 * Callbacks are invoked on background threads — post to the UI thread yourself.
 */
class FrameLinkHost(
    private val deviceName: String,
    private val tcpPort: Int = TCP_PORT,
    private val discoveryPort: Int = DISCOVERY_PORT,
    private val onConnected: (id: Int, name: String, sampleRate: Int, fftSize: Int) -> Unit,
    private val onDisconnected: (id: Int) -> Unit,
    private val onFrame: (id: Int, frame: SpectrumFrame) -> Unit,
    private val onLog: (String) -> Unit,
) {

    companion object {
        const val TCP_PORT = 8902
        const val DISCOVERY_PORT = 8901
        const val DISCOVER_PROBE = "SPK_DISCOVER"
        const val HOST_REPLY = "SPK_HOST"
    }

    @Volatile
    private var running = false
    private var server: ServerSocket? = null
    private var udp: DatagramSocket? = null
    private val ids = AtomicInteger(1)
    private val clients = mutableSetOf<Socket>()

    fun start() {
        if (running) return
        running = true
        thread(name = "lan-host-tcp", isDaemon = true) { acceptLoop() }
        thread(name = "lan-host-udp", isDaemon = true) { discoveryLoop() }
    }

    fun stop() {
        running = false
        try { server?.close() } catch (_: Exception) {}
        try { udp?.close() } catch (_: Exception) {}
        val snapshot = synchronized(clients) { clients.toList() }
        snapshot.forEach { try { it.close() } catch (_: Exception) {} }
        synchronized(clients) { clients.clear() }
        server = null
        udp = null
    }

    private fun acceptLoop() {
        try {
            val ss = ServerSocket()
            ss.reuseAddress = true
            ss.bind(InetSocketAddress(tcpPort))
            server = ss
            onLog("主机监听 :$tcpPort")
            while (running) {
                val socket = ss.accept()
                val id = ids.getAndIncrement()
                thread(name = "lan-client-$id", isDaemon = true) { handleClient(id, socket) }
            }
        } catch (e: Exception) {
            if (running) onLog("监听失败: ${e.message}")
        }
    }

    private fun handleClient(id: Int, socket: Socket) {
        var name = ""
        synchronized(clients) { clients.add(socket) }
        try {
            socket.tcpNoDelay = true
            val input = DataInputStream(BufferedInputStream(socket.getInputStream()))
            val hello = readLine(input)
            var sampleRate = 48000
            var fftSize = 4096
            try {
                val jo = JSONObject(hello)
                name = jo.optString("name", name)
                sampleRate = jo.optInt("sampleRate", sampleRate)
                fftSize = jo.optInt("fftSize", fftSize)
            } catch (_: Exception) {
            }
            onConnected(id, name, sampleRate, fftSize)
            val buf = ByteArray(FrameCodec.PACKET_SIZE)
            while (running) {
                input.readFully(buf)
                val frame = FrameCodec.unpack(buf, System.currentTimeMillis())
                if (frame != null) onFrame(id, frame)
            }
        } catch (_: Exception) {
            // client went away
        } finally {
            synchronized(clients) { clients.remove(socket) }
            try { socket.close() } catch (_: Exception) {}
            onDisconnected(id)
        }
    }

    private fun readLine(input: InputStream): String {
        // Read raw bytes and decode as UTF-8 so non-ASCII device names stay intact.
        val out = java.io.ByteArrayOutputStream()
        while (true) {
            val c = input.read()
            if (c == -1 || c == '\n'.code) break
            if (c != '\r'.code) out.write(c)
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private fun discoveryLoop() {
        try {
            val sock = DatagramSocket(null)
            sock.reuseAddress = true
            sock.setBroadcast(true)
            sock.bind(InetSocketAddress(discoveryPort))
            udp = sock
            val buf = ByteArray(64)
            while (running) {
                val packet = DatagramPacket(buf, buf.size)
                sock.receive(packet)
                val msg = String(packet.data, 0, packet.length)
                if (msg.startsWith(DISCOVER_PROBE)) {
                    val reply = "$HOST_REPLY|$deviceName"
                    val bytes = reply.toByteArray()
                    sock.send(DatagramPacket(bytes, bytes.size, packet.address, packet.port))
                }
            }
        } catch (e: Exception) {
            if (running) onLog("发现服务异常: ${e.message}")
        }
    }
}
