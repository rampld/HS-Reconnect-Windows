package com.rampld.hsreconnect

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class ReconnectVpnService : VpnService() {

    companion object {
        @Volatile var isVpnActive = false
        @Volatile var isMenuReady = false
        @Volatile private var lastHsPacketTime = 0L

        fun isHsTrafficActive(): Boolean {
            return System.currentTimeMillis() - lastHsPacketTime < 15_000L
        }
    }

    private var vpnInterface: ParcelFileDescriptor? = null
    private val running = AtomicBoolean(false)
    private val tcpSessions = ConcurrentHashMap<String, TcpSession>()
    private val udpExecutor = Executors.newCachedThreadPool()
    private val tcpExecutor = Executors.newCachedThreadPool()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startVpnForegroundNotif()
        when (intent?.action) {
            "START" -> startVpn()
            "RESET" -> resetGameConnections()
            "STOP" -> stopVpn()
        }
        return START_NOT_STICKY
    }

    private fun startVpnForegroundNotif() {
        val chId = "hs_vpn_ch"
        if (Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel(chId, "HS Local Bridge", NotificationManager.IMPORTANCE_MIN)
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
        val notif = Notification.Builder(this, chId)
            .setContentTitle("HS Reconnect Bridge")
            .setContentText("Local connection bridge active")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(2, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(2, notif)
        }
    }
    private fun startVpn() {
        if (running.get()) return
        try {
            val builder = Builder()
                .setSession("HS Reconnect")
                .addAddress("10.0.0.2", 24)
                .addRoute("0.0.0.0", 0)
                .addDnsServer("8.8.8.8")
                .addDnsServer("1.1.1.1")
                .setMtu(1500)

            try {
                builder.addDisallowedApplication(packageName)
            } catch (_: Exception) {}

            vpnInterface = builder.establish()
            if (vpnInterface == null) {
                isVpnActive = false
                stopSelf()
                return
            }

            running.set(true)
            isVpnActive = true
            isMenuReady = false

            Thread({ runTunLoop() }, "HS-TunLoop").start()
        } catch (_: Exception) {
            isVpnActive = false
            stopSelf()
        }
    }

    private fun stopVpn() {
        running.set(false)
        isVpnActive = false
        isMenuReady = false
        for (s in tcpSessions.values) s.close()
        tcpSessions.clear()
        try { vpnInterface?.close() } catch (_: Exception) {}
        vpnInterface = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun resetGameConnections() {
        val toClose = mutableListOf<String>()
        for ((key, session) in tcpSessions) {
            if (session.isGameMatchConnection()) {
                session.sendRstToClient()
                session.close()
                toClose.add(key)
            }
        }
        for (k in toClose) tcpSessions.remove(k)
    }

    override fun onRevoke() {
        stopVpn()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopVpn()
        super.onDestroy()
    }
    private fun runTunLoop() {
        val fd = vpnInterface?.fileDescriptor ?: return
        val input = FileInputStream(fd)
        val output = FileOutputStream(fd)
        val buf = ByteArray(32767)

        while (running.get()) {
            try {
                val len = input.read(buf)
                if (len <= 0) {
                    Thread.sleep(5)
                    continue
                }
                val packet = ByteArray(len)
                System.arraycopy(buf, 0, packet, 0, len)
                handleIpPacket(packet, output)
            } catch (_: Exception) {
                if (!running.get()) break
            }
        }
    }

    private fun handleIpPacket(pkt: ByteArray, tunOut: FileOutputStream) {
        if (pkt.size < 20) return
        val version = (pkt[0].toInt() shr 4) and 0xF
        if (version != 4) return

        val ihl = (pkt[0].toInt() and 0xF) * 4
        if (pkt.size < ihl) return

        val protocol = pkt[9].toInt() and 0xFF
        val srcIp = "${pkt[12].toInt() and 0xFF}.${pkt[13].toInt() and 0xFF}.${pkt[14].toInt() and 0xFF}.${pkt[15].toInt() and 0xFF}"
        val dstIp = "${pkt[16].toInt() and 0xFF}.${pkt[17].toInt() and 0xFF}.${pkt[18].toInt() and 0xFF}.${pkt[19].toInt() and 0xFF}"

        if (protocol == 17) {
            handleUdpPacket(pkt, ihl, srcIp, dstIp, tunOut)
        } else if (protocol == 6) {
            handleTcpPacket(pkt, ihl, srcIp, dstIp, tunOut)
        }
    }

    private fun handleUdpPacket(pkt: ByteArray, ihl: Int, srcIp: String, dstIp: String, tunOut: FileOutputStream) {
        if (pkt.size < ihl + 8) return
        val srcPort = ((pkt[ihl].toInt() and 0xFF) shl 8) or (pkt[ihl + 1].toInt() and 0xFF)
        val dstPort = ((pkt[ihl + 2].toInt() and 0xFF) shl 8) or (pkt[ihl + 3].toInt() and 0xFF)
        val payloadLen = pkt.size - (ihl + 8)
        if (payloadLen <= 0) return

        val payload = ByteArray(payloadLen)
        System.arraycopy(pkt, ihl + 8, payload, 0, payloadLen)

        udpExecutor.execute {
            var ds: DatagramSocket? = null
            try {
                ds = DatagramSocket()
                protect(ds)
                ds.soTimeout = 4000
                val outPkt = DatagramPacket(payload, payload.size, InetAddress.getByName(dstIp), dstPort)
                ds.send(outPkt)

                val respBuf = ByteArray(4096)
                val respPkt = DatagramPacket(respBuf, respBuf.size)
                ds.receive(respPkt)

                val respData = ByteArray(respPkt.length)
                System.arraycopy(respBuf, 0, respData, 0, respPkt.length)
                val ipResp = buildUdpIpPacket(dstIp, dstPort, srcIp, srcPort, respData)
                synchronized(tunOut) {
                    tunOut.write(ipResp)
                }
            } catch (_: Exception) {
            } finally {
                try { ds?.close() } catch (_: Exception) {}
            }
        }
    }
    private fun handleTcpPacket(pkt: ByteArray, ihl: Int, srcIp: String, dstIp: String, tunOut: FileOutputStream) {
        if (pkt.size < ihl + 20) return
        val srcPort = ((pkt[ihl].toInt() and 0xFF) shl 8) or (pkt[ihl + 1].toInt() and 0xFF)
        val dstPort = ((pkt[ihl + 2].toInt() and 0xFF) shl 8) or (pkt[ihl + 3].toInt() and 0xFF)
        val seq = ByteBuffer.wrap(pkt, ihl + 4, 4).int.toLong() and 0xFFFFFFFFL
        val ack = ByteBuffer.wrap(pkt, ihl + 8, 4).int.toLong() and 0xFFFFFFFFL
        val dataOffset = ((pkt[ihl + 12].toInt() shr 4) and 0xF) * 4
        val flags = pkt[ihl + 13].toInt() and 0xFF

        if (dstPort in listOf(1119, 3724, 6112, 6113, 6114) || dstPort in 20000..40000) {
            lastHsPacketTime = System.currentTimeMillis()
            if (dstPort == 1119 || dstPort == 3724) isMenuReady = true
        }

        val key = "$srcIp:$srcPort->$dstIp:$dstPort"
        val syn = (flags and 0x02) != 0
        val fin = (flags and 0x01) != 0
        val rst = (flags and 0x04) != 0

        if (rst) {
            tcpSessions.remove(key)?.close()
            return
        }

        if (syn) {
            tcpSessions.remove(key)?.close()
            val session = TcpSession(srcIp, srcPort, dstIp, dstPort, seq, tunOut)
            tcpSessions[key] = session
            tcpExecutor.execute { session.connectAndPump() }
            return
        }

        val session = tcpSessions[key] ?: return
        if (fin) {
            session.sendAck(seq + 1)
            tcpSessions.remove(key)?.close()
            return
        }

        val payloadStart = ihl + dataOffset
        if (pkt.size > payloadStart) {
            val dataLen = pkt.size - payloadStart
            val data = ByteArray(dataLen)
            System.arraycopy(pkt, payloadStart, data, 0, dataLen)
            session.sendToRemote(data, seq)
        }
    }

    inner class TcpSession(
        private val clientIp: String,
        private val clientPort: Int,
        private val remoteIp: String,
        private val remotePort: Int,
        initialClientSeq: Long,
        private val tunOut: FileOutputStream
    ) {
        private var socket: Socket? = null
        private var clientNextSeq = (initialClientSeq + 1) and 0xFFFFFFFFL
        private var serverSeq = (System.nanoTime() and 0x7FFFFFFFL)
        private val active = AtomicBoolean(true)

        fun isGameMatchConnection(): Boolean {
            return remotePort != 443 && remotePort != 80 && remotePort != 1119
        }
        fun connectAndPump() {
            try {
                val s = Socket()
                protect(s)
                s.connect(InetSocketAddress(remoteIp, remotePort), 6000)
                socket = s

                // SYN-ACK клиенту
                writeTcp(0x12, ByteArray(0))
                serverSeq = (serverSeq + 1) and 0xFFFFFFFFL

                val inStream = s.getInputStream()
                val buf = ByteArray(8192)
                while (active.get() && running.get()) {
                    val read = inStream.read(buf)
                    if (read <= 0) break
                    val chunk = ByteArray(read)
                    System.arraycopy(buf, 0, chunk, 0, read)
                    lastHsPacketTime = System.currentTimeMillis()
                    if (remotePort == 1119 || remotePort == 3724) isMenuReady = true

                    val textCheck = String(chunk, Charsets.ISO_8859_1)
                    if (textCheck.contains("CONCEDED")) {
                        OverlayService.onConcedeDetected?.invoke()
                    }

                    writeTcp(0x18, chunk)
                    serverSeq = (serverSeq + read) and 0xFFFFFFFFL
                }
            } catch (_: Exception) {
            } finally {
                if (active.get()) {
                    writeTcp(0x11, ByteArray(0))
                }
                close()
            }
        }

        fun sendToRemote(data: ByteArray, seq: Long) {
            if (!active.get()) return
            try {
                if (seq >= clientNextSeq) {
                    clientNextSeq = (seq + data.size) and 0xFFFFFFFFL
                }
                writeTcp(0x10, ByteArray(0))
                socket?.getOutputStream()?.write(data)
                socket?.getOutputStream()?.flush()
            } catch (_: Exception) {
                close()
            }
        }

        fun sendAck(newAck: Long) {
            clientNextSeq = newAck and 0xFFFFFFFFL
            writeTcp(0x10, ByteArray(0))
        }

        fun sendRstToClient() {
            writeTcp(0x14, ByteArray(0))
        }

        fun close() {
            if (!active.getAndSet(false)) return
            try { socket?.close() } catch (_: Exception) {}
            socket = null
        }

        private fun writeTcp(flags: Int, payload: ByteArray) {
            val pkt = buildTcpIpPacket(remoteIp, remotePort, clientIp, clientPort, serverSeq, clientNextSeq, flags, payload)
            synchronized(tunOut) {
                try { tunOut.write(pkt) } catch (_: Exception) {}
            }
        }
    }
    private fun buildUdpIpPacket(srcIp: String, srcPort: Int, dstIp: String, dstPort: Int, payload: ByteArray): ByteArray {
        val totalLen = 20 + 8 + payload.size
        val pkt = ByteArray(totalLen)
        pkt[0] = 0x45
        pkt[2] = (totalLen shr 8).toByte()
        pkt[3] = totalLen.toByte()
        pkt[8] = 64
        pkt[9] = 17
        writeIp(pkt, 12, srcIp)
        writeIp(pkt, 16, dstIp)
        val ipSum = checksum(pkt, 0, 20)
        pkt[10] = (ipSum shr 8).toByte()
        pkt[11] = ipSum.toByte()

        val udpLen = 8 + payload.size
        pkt[20] = (srcPort shr 8).toByte()
        pkt[21] = srcPort.toByte()
        pkt[22] = (dstPort shr 8).toByte()
        pkt[23] = dstPort.toByte()
        pkt[24] = (udpLen shr 8).toByte()
        pkt[25] = udpLen.toByte()
        System.arraycopy(payload, 0, pkt, 28, payload.size)
        return pkt
    }

    private fun buildTcpIpPacket(
        srcIp: String, srcPort: Int, dstIp: String, dstPort: Int,
        seq: Long, ack: Long, flags: Int, payload: ByteArray
    ): ByteArray {
        val totalLen = 20 + 20 + payload.size
        val pkt = ByteArray(totalLen)
        pkt[0] = 0x45
        pkt[2] = (totalLen shr 8).toByte()
        pkt[3] = totalLen.toByte()
        pkt[8] = 64
        pkt[9] = 6
        writeIp(pkt, 12, srcIp)
        writeIp(pkt, 16, dstIp)
        val ipSum = checksum(pkt, 0, 20)
        pkt[10] = (ipSum shr 8).toByte()
        pkt[11] = ipSum.toByte()

        val bb = ByteBuffer.wrap(pkt, 20, 20)
        bb.putShort(srcPort.toShort())
        bb.putShort(dstPort.toShort())
        bb.putInt(seq.toInt())
        bb.putInt(ack.toInt())
        pkt[32] = 0x50
        pkt[33] = flags.toByte()
        pkt[34] = 0x7F
        pkt[35] = 0xFF.toByte()
        System.arraycopy(payload, 0, pkt, 40, payload.size)

        val pseudo = ByteBuffer.allocate(12 + 20 + payload.size)
        writeIp(pseudo.array(), 0, srcIp)
        writeIp(pseudo.array(), 4, dstIp)
        pseudo.put(8, 0)
        pseudo.put(9, 6)
        pseudo.putShort(10, (20 + payload.size).toShort())
        System.arraycopy(pkt, 20, pseudo.array(), 12, 20 + payload.size)
        val tcpSum = checksum(pseudo.array(), 0, pseudo.capacity())
        pkt[36] = (tcpSum shr 8).toByte()
        pkt[37] = tcpSum.toByte()
        return pkt
    }

    private fun writeIp(buf: ByteArray, offset: Int, ip: String) {
        val parts = ip.split(".")
        for (i in 0..3) buf[offset + i] = parts[i].toInt().toByte()
    }

    private fun checksum(buf: ByteArray, offset: Int, len: Int): Int {
        var sum = 0
        var i = offset
        while (i < offset + len - 1) {
            sum += ((buf[i].toInt() and 0xFF) shl 8) or (buf[i + 1].toInt() and 0xFF)
            i += 2
        }
        if (len % 2 == 1) sum += (buf[offset + len - 1].toInt() and 0xFF) shl 8
        while ((sum shr 16) != 0) sum = (sum and 0xFFFF) + (sum shr 16)
        return sum.inv() and 0xFFFF
    }
}
