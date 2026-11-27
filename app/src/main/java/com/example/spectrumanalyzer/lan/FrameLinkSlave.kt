package com.example.spectrumanalyzer.lan

import com.example.spectrumanalyzer.dsp.SpectrumFrame
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import kotlin.concurrent.thread

/**
 * Slave-device side of the LAN link: captures locally, discovers the main
 * device over UDP broadcast, then streams compact frames over TCP.
 *
 * Status callbacks run on a background thread — post to the UI thread yourself.
 */
class FrameLinkSlave(
    private val deviceName: String,
    private val localIpProvider: () -> String,
    private val onStatus: (String) -> Unit,
    private val tcpPort: Int = FrameLinkHost.TCP_PORT,
    private val discoveryPort: Int = FrameLinkHost.DISCOVERY_PORT,
) {

    @Volatile
    private var running = false

    @Volatile
    private var connected = false

    @Volatile
    private var manualIp: String? = null

    private var worker: Thread? = null
    private var socket: Socket? = null
    private var out: DataOutputStream? = null
    private var sampleRate = 48000
    private var fftSize = 4096

    val isConnected: Boolean get() = connected

    fun start(sampleRate: Int, fftSize: Int) {
        this.sampleRate = sampleRate
        this.fftSize = fftSize
        if (running) return
        running = true
        connected = false
        worker = thread(name = "lan-slave", isDaemon = true) { loop() }
    }

    fun stop() {
        running = false
        closeSocket()
        worker?.interrupt()
        worker = null
    }

    /** Manual fallback when UDP broadcast is blocked by the network. */
    fun connectTo(ip: String) {
        val v = ip.trim()
        if (v.isEmpty()) return
        manualIp = v
        closeSocket()
        connected = false
        if (!running) start(sampleRate, fftSize)
    }

    /** Forget the manual address and fall back to UDP discovery. */
    fun rediscover() {
        manualIp = null
        closeSocket()
        connected = false
        onStatus("正在自动发现主机…")
        if (!running) start(sampleRate, fftSize)
    }

    fun send(frame: SpectrumFrame) {
        if (!connected) return
        val o = out ?: return
        try {
            synchronized(this) {
                o.write(FrameCodec.pack(frame))
                o.flush()
            }
        } catch (e: Exception) {
            connected = false
            closeSocket()
            onStatus("连接中断，正在重连…")
        }
    }

    private fun loop() {
        while (running) {
            if (connected) {
                sleep(200)
                continue
            }
            val ip = manualIp ?: discover()
            if (ip == null) {
                onStatus("未发现主机，正在重试…")
                sleep(1500)
                continue
            }
            connect(ip)
            if (!connected) sleep(1500)
        }
    }

    private fun discover(): String? {
        var sock: DatagramSocket? = null
        return try {
            sock = DatagramSocket()
            sock.setBroadcast(true)
            sock.soTimeout = 1000
            val bytes = FrameLinkHost.DISCOVER_PROBE.toByteArray()
            sock.send(
                DatagramPacket(
                    bytes, bytes.size,
                    InetAddress.getByName("255.255.255.255"),
                    discoveryPort
                )
            )
            val buf = ByteArray(64)
            val packet = DatagramPacket(buf, buf.size)
            sock.receive(packet)
            val reply = String(packet.data, 0, packet.length)
            if (reply.startsWith(FrameLinkHost.HOST_REPLY)) packet.address.hostAddress else null
        } catch (_: SocketTimeoutException) {
            null
        } catch (_: Exception) {
            null
        } finally {
            try { sock?.close() } catch (_: Exception) {}
        }
    }

    private fun connect(ip: String) {
        try {
            val s = Socket()
            s.tcpNoDelay = true
            s.connect(InetSocketAddress(ip, tcpPort), 2500)
            val o = DataOutputStream(BufferedOutputStream(s.getOutputStream()))
            val hello = JSONObject().apply {
                put("name", deviceName)
                put("sampleRate", sampleRate)
                put("fftSize", fftSize)
                put("ip", localIpProvider())
            }.toString() + "\n"
            o.write(hello.toByteArray(Charsets.UTF_8))
            o.flush()
            socket = s
            out = o
            connected = true
            onStatus("已连接主机 $ip")
        } catch (e: Exception) {
            connected = false
            closeSocket()
            onStatus("连接失败: ${e.message}")
        }
    }

    private fun closeSocket() {
        try { out?.close() } catch (_: Exception) {}
        try { socket?.close() } catch (_: Exception) {}
        out = null
        socket = null
    }

    private fun sleep(ms: Long) {
        try { Thread.sleep(ms) } catch (_: InterruptedException) {}
    }
}
