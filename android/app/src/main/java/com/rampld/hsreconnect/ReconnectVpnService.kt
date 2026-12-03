package com.rampld.hsreconnect

import android.content.Intent
import android.net.VpnService
import android.os.ParcelFileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.DatagramChannel
import java.nio.channels.SocketChannel
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class ReconnectVpnService : VpnService() {
    companion object {
        @Volatile var isMenuReady = false
        @Volatile var isVpnActive = false
        @Volatile var lastPacketTime = 0L
        fun isHsTrafficActive(): Boolean = (System.currentTimeMillis() - lastPacketTime) < 3_500L
    }

    private var vpnInterface: ParcelFileDescriptor? = null
    @Volatile private var tunOutput: FileOutputStream? = null
    private val udpPool: ExecutorService = Executors.newFixedThreadPool(6)
    private val tcpPool: ExecutorService = Executors.newCachedThreadPool()
    @Volatile private var running = false
    @Volatile private var lastManualResetTime = 0L
    @Volatile private var lastConcedeTriggerTime = 0L

    private data class TcpSession(
        val srcIp: ByteArray,
        val dstIp: ByteArray,
        val srcPort: Int,
        val dstPort: Int,
        val channel: SocketChannel,
        var seqToClient: Long,
        var ackToClient: Long,
        val createdAt: Long = System.currentTimeMillis(),
        var bytesExchanged: Long = 0L
    )

    private val tcpSessions = ConcurrentHashMap<String, TcpSession>()
    private val protectedPorts = setOf(80, 443, 1119)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            "START" -> startVpn()
            "RESTART" -> { stopVpn(); startVpn() }
            "RESET" -> triggerMatchReset()
            "STOP" -> { stopVpn(); stopSelf() }
        }
        return START_STICKY
    }

    private fun triggerMatchReset() {
        lastManualResetTime = System.currentTimeMillis()
        val toKill = tcpSessions.values.filter { it.dstPort !in protectedPorts }
        for (s in toKill) {
            try { s.channel.close() } catch (_: Exception) {}
            sendTcpRstToClient(s)
            tcpSessions.remove("${s.srcPort}:${s.dstPort}")
        }
    }

    private fun checkLegitConcede(session: TcpSession) {
        if (session.dstPort in protectedPorts) return
        val now = System.currentTimeMillis()
        val matchDuration = now - session.createdAt
        val battleNetAlive = tcpSessions.values.any { it.dstPort == 1119 && it.channel.isOpen }

        if (battleNetAlive &&
            matchDuration >= 3_500L &&
            session.bytesExchanged >= 1_500L &&
            (now - lastManualResetTime) > 5_000L &&
            (now - lastConcedeTriggerTime) > 8_000L
        ) {
            lastConcedeTriggerTime = now
            OverlayService.onConcedeDetected?.invoke()
        }
    }

    private fun onSessionClosed(session: TcpSession, byClientFin: Boolean) {
        if (session.dstPort == 1119) {
            val stillHasBnet = tcpSessions.values.any { it.dstPort == 1119 && it.channel.isOpen }
            if (!stillHasBnet) isMenuReady = false
        } else if (byClientFin) {
            checkLegitConcede(session)
        }
    }

    private fun startVpn() {
        if (running) return
        try {
            val builder = Builder()
                .setSession("HS Reconnect")
                .addAddress("10.0.0.2", 32)
                .addRoute("0.0.0.0", 0)
            try { builder.addAllowedApplication("com.blizzard.wtcg.hearthstone") } catch (_: Exception) {}
            val pfd = builder.establish() ?: return
            vpnInterface = pfd
            tunOutput = FileOutputStream(pfd.fileDescriptor)
            running = true
            isVpnActive = true
            Thread({ runTunLoop(pfd) }, "HS-TUN-Loop").start()
        } catch (_: Exception) {}
    }

    private fun forwardUdpPacket(packet: ByteArray, ihl: Int, len: Int, output: FileOutputStream) {
        if (len < ihl + 8) return
        val srcIp = packet.copyOfRange(12, 16)
        val dstIp = packet.copyOfRange(16, 20)
        val srcPort = ((packet[ihl].toInt() and 0xFF) shl 8) or (packet[ihl + 1].toInt() and 0xFF)
        val dstPort = ((packet[ihl + 2].toInt() and 0xFF) shl 8) or (packet[ihl + 3].toInt() and 0xFF)
        val payloadOffset = ihl + 8
        if (len - payloadOffset <= 0) return
        val payload = packet.copyOfRange(payloadOffset, len)

        udpPool.execute {
            var ch: DatagramChannel? = null
            try {
                ch = DatagramChannel.open()
                protect(ch.socket())
                ch.socket().soTimeout = 4000
                ch.connect(InetSocketAddress(InetAddress.getByAddress(dstIp), dstPort))
                ch.write(ByteBuffer.wrap(payload))
                val respBuf = ByteBuffer.allocate(8192)
                val read = ch.read(respBuf)
                if (read > 0) {
                    respBuf.flip()
                    val respData = ByteArray(read)
                    respBuf.get(respData)
                    sendUdpPacket(output, dstIp, srcIp, dstPort, srcPort, respData)
                }
            } catch (_: Exception) {
            } finally {
                try { ch?.close() } catch (_: Exception) {}
            }
        }
    }

    private fun sendUdpPacket(out: FileOutputStream, srcIp: ByteArray, dstIp: ByteArray, srcPort: Int, dstPort: Int, payload: ByteArray) {
        val udpLen = 8 + payload.size
        val totalLen = 20 + udpLen
        val buf = ByteBuffer.allocate(totalLen)
        buf.put(0x45.toByte()); buf.put(0x00.toByte()); buf.putShort(totalLen.toShort())
        buf.putShort(0); buf.putShort(0x4000.toShort()); buf.put(64.toByte()); buf.put(17.toByte()); buf.putShort(0)
        buf.put(srcIp); buf.put(dstIp)
        buf.putShort(10, checksum(buf.array(), 0, 20))
        buf.putShort(20, srcPort.toShort()); buf.putShort(22, dstPort.toShort())
        buf.putShort(24, udpLen.toShort()); buf.putShort(26, 0)
        buf.put(payload)
        synchronized(out) { try { out.write(buf.array()) } catch (_: Exception) {} }
    }

    private fun runTunLoop(pfd: ParcelFileDescriptor) {
        val input = FileInputStream(pfd.fileDescriptor)
        val output = tunOutput ?: FileOutputStream(pfd.fileDescriptor)
        val packet = ByteArray(32767)

        while (running) {
            val len = try { input.read(packet) } catch (_: Exception) { -1 }
            if (len <= 0) { if (!running) break; Thread.sleep(5); continue }
            lastPacketTime = System.currentTimeMillis()
            if (((packet[0].toInt() shr 4) and 0xF) != 4 || len < 20) continue
            val ihl = (packet[0].toInt() and 0xF) * 4
            val proto = packet[9].toInt() and 0xFF

            if (proto == 17) {
                forwardUdpPacket(packet, ihl, len, output)
                continue
            }
            if (proto != 6 || len < ihl + 20) continue

            val srcIp = packet.copyOfRange(12, 16)
            val dstIp = packet.copyOfRange(16, 20)
            val srcPort = ((packet[ihl].toInt() and 0xFF) shl 8) or (packet[ihl + 1].toInt() and 0xFF)
            val dstPort = ((packet[ihl + 2].toInt() and 0xFF) shl 8) or (packet[ihl + 3].toInt() and 0xFF)
            val seq = ByteBuffer.wrap(packet, ihl + 4, 4).int.toLong() and 0xFFFFFFFFL
            val flags = packet[ihl + 13].toInt() and 0xFF
            val payloadOffset = ihl + (((packet[ihl + 12].toInt() shr 4) and 0xF) * 4)
            val payloadLen = len - payloadOffset

            if (payloadLen > 40) isMenuReady = true

            val key = "$srcPort:$dstPort"
            if ((flags and 0x02) != 0) {
                tcpSessions.remove(key)?.let { try { it.channel.close() } catch (_: Exception) {} }
                tcpPool.execute {
                    try {
                        val ch = SocketChannel.open()
                        protect(ch.socket())
                        ch.socket().tcpNoDelay = true
                        ch.connect(InetSocketAddress(InetAddress.getByAddress(dstIp), dstPort))
                        ch.configureBlocking(true)
                        val sSeq = System.nanoTime() and 0x7FFFFFFFL
                        val session = TcpSession(srcIp, dstIp, srcPort, dstPort, ch, sSeq + 1, seq + 1)
                        tcpSessions[key] = session
                        sendTcpPacket(output, session, 0x12, sSeq, seq + 1, ByteArray(0))
                        readFromRemote(ch, session, output, key)
                    } catch (_: Exception) {
                        sendRawRst(output, dstIp, srcIp, dstPort, srcPort, 0, seq + 1)
                    }
                }
                continue
            }

            val session = tcpSessions[key] ?: continue
            if ((flags and 0x05) != 0) {
                try { session.channel.close() } catch (_: Exception) {}
                tcpSessions.remove(key)
                onSessionClosed(session, byClientFin = (flags and 0x01) != 0)
                continue
            }
            if (payloadLen > 0) {
                session.bytesExchanged += payloadLen
                session.ackToClient = seq + payloadLen
                sendTcpPacket(output, session, 0x10, session.seqToClient, session.ackToClient, ByteArray(0))
                try {
                    session.channel.write(ByteBuffer.wrap(packet, payloadOffset, payloadLen))
                } catch (_: Exception) {
                    try { session.channel.close() } catch (_: Exception) {}
                    tcpSessions.remove(key)
                    onSessionClosed(session, byClientFin = false)
                }
            }
        }
    }

    private fun readFromRemote(ch: SocketChannel, session: TcpSession, output: FileOutputStream, key: String) {
        val buf = ByteBuffer.allocate(16384)
        try {
            while (running && ch.isOpen) {
                buf.clear()
                val read = ch.read(buf)
                if (read <= 0) break
                session.bytesExchanged += read
                val data = ByteArray(read)
                buf.flip(); buf.get(data)
                sendTcpPacket(output, session, 0x18, session.seqToClient, session.ackToClient, data)
                session.seqToClient = (session.seqToClient + read) and 0xFFFFFFFFL
            }
        } catch (_: Exception) {
        } finally {
            try { ch.close() } catch (_: Exception) {}
            if (tcpSessions.remove(key) != null) {
                onSessionClosed(session, byClientFin = true)
                sendTcpPacket(output, session, 0x11, session.seqToClient, session.ackToClient, ByteArray(0))
            }
        }
    }

    private fun sendTcpRstToClient(s: TcpSession) {
        val out = tunOutput ?: return
        sendTcpPacket(out, s, 0x14, s.seqToClient, s.ackToClient, ByteArray(0))
    }

    private fun sendRawRst(out: FileOutputStream, srcIp: ByteArray, dstIp: ByteArray, srcPort: Int, dstPort: Int, seq: Long, ack: Long) {
        val dummy = TcpSession(dstIp, srcIp, dstPort, srcPort, SocketChannel.open().apply { close() }, seq, ack)
        sendTcpPacket(out, dummy, 0x14, seq, ack, ByteArray(0))
    }

    private fun sendTcpPacket(out: FileOutputStream, s: TcpSession, flags: Int, seq: Long, ack: Long, payload: ByteArray) {
        val totalLen = 40 + payload.size
        val buf = ByteBuffer.allocate(totalLen)
        buf.put(0x45.toByte()); buf.put(0x00.toByte()); buf.putShort(totalLen.toShort())
        buf.putShort(0); buf.putShort(0x4000.toShort()); buf.put(64.toByte()); buf.put(6.toByte()); buf.putShort(0)
        buf.put(s.dstIp); buf.put(s.srcIp)
        buf.putShort(10, checksum(buf.array(), 0, 20))
        buf.putShort(20, s.dstPort.toShort()); buf.putShort(22, s.srcPort.toShort())
        buf.putInt(24, seq.toInt()); buf.putInt(28, ack.toInt())
        buf.put(32, 0x50.toByte()); buf.put(33, flags.toByte()); buf.putShort(34, 65535.toShort())
        if (payload.isNotEmpty()) { buf.position(40); buf.put(payload) }
        buf.putShort(36, tcpChecksum(buf.array(), s.dstIp, s.srcIp, 20 + payload.size))
        synchronized(out) { try { out.write(buf.array()) } catch (_: Exception) {} }
    }

    private fun checksum(data: ByteArray, offset: Int, length: Int): Short {
        var sum = 0L; var i = offset
        while (i < offset + length - 1) {
            sum += ((data[i].toInt() and 0xFF) shl 8) or (data[i + 1].toInt() and 0xFF); i += 2
        }
        if (i < offset + length) sum += (data[i].toInt() and 0xFF) shl 8
        while ((sum shr 16) != 0L) sum = (sum and 0xFFFF) + (sum shr 16)
        return (sum.inv() and 0xFFFF).toShort()
    }

    private fun tcpChecksum(pkt: ByteArray, srcIp: ByteArray, dstIp: ByteArray, tcpLen: Int): Short {
        val pseudo = ByteBuffer.allocate(12 + tcpLen)
        pseudo.put(srcIp); pseudo.put(dstIp); pseudo.put(0); pseudo.put(6); pseudo.putShort(tcpLen.toShort())
        pseudo.put(pkt, 20, tcpLen)
        return checksum(pseudo.array(), 0, pseudo.capacity())
    }

    private fun stopVpn() {
        running = false
        isVpnActive = false
        isMenuReady = false
        for (s in tcpSessions.values) { try { s.channel.close() } catch (_: Exception) {} }
        tcpSessions.clear()
        try { vpnInterface?.close() } catch (_: Exception) {}
        vpnInterface = null
    }

    override fun onRevoke() { stopVpn(); stopSelf(); super.onRevoke() }

    override fun onDestroy() { stopVpn(); udpPool.shutdownNow(); tcpPool.shutdownNow(); super.onDestroy() }
}
