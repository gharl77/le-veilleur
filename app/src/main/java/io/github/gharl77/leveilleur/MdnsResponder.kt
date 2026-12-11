package io.github.gharl77.leveilleur

import android.content.Context
import android.net.wifi.WifiManager
import android.util.Log
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketTimeoutException

/**
 * Répondeur mDNS minimal : publie « <nom>.local » → adresse IPv4 de l'appareil,
 * pour accéder aux réglages via http://<nom>.local:8080 sans connaître l'IP.
 */
class MdnsResponder(context: Context) {

    private val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
    private val group: InetAddress = InetAddress.getByName("224.0.0.251")

    @Volatile private var running = false
    @Volatile private var socket: MulticastSocket? = null
    private var lock: WifiManager.MulticastLock? = null
    private var thread: Thread? = null

    private val host: String get() = SettingsStore.current.deviceName + ".local"

    fun start() {
        if (running) return
        running = true
        lock = wifi?.createMulticastLock("leveilleur-mdns")?.apply {
            setReferenceCounted(false)
            acquire()
        }
        thread = Thread({ loop() }, "mdns").apply { isDaemon = true; start() }
    }

    fun stop() {
        running = false
        socket?.close()
        lock?.let { if (it.isHeld) it.release() }
    }

    /** Annonce spontanée (au démarrage ou après un changement de nom). */
    fun announce() {
        val s = socket ?: return
        Thread {
            try {
                repeat(2) {
                    val ip = App.localIp() ?: return@Thread
                    val data = response(null, ip, legacy = false, nsecOnly = false)
                    s.send(DatagramPacket(data, data.size, group, PORT))
                    Thread.sleep(1000)
                }
            } catch (_: Exception) { }
        }.start()
    }

    private fun loop() {
        while (running) {
            var s: MulticastSocket? = null
            try {
                val ip = App.localIp()
                if (ip == null) { Thread.sleep(5000); continue }
                val iface = NetworkInterface.getNetworkInterfaces().toList().firstOrNull { ni ->
                    ni.inetAddresses.toList().any { it is Inet4Address && it.hostAddress == ip }
                }
                s = MulticastSocket(null).apply {
                    reuseAddress = true
                    bind(InetSocketAddress(PORT))
                    timeToLive = 255
                    soTimeout = 30_000
                    if (iface != null) {
                        networkInterface = iface
                        joinGroup(InetSocketAddress(group, PORT), iface)
                    } else {
                        @Suppress("DEPRECATION")
                        joinGroup(group)
                    }
                }
                socket = s
                announce()
                val buf = ByteArray(9000)
                while (running) {
                    val p = DatagramPacket(buf, buf.size)
                    try {
                        s.receive(p)
                    } catch (e: SocketTimeoutException) {
                        // Adresse IP changée : on recrée le socket sur la bonne interface
                        if (App.localIp() != ip) break else continue
                    }
                    handle(s, p)
                }
            } catch (e: Exception) {
                if (running) {
                    Log.w(TAG, "mDNS : ${e.message}")
                    try { Thread.sleep(5000) } catch (_: InterruptedException) { }
                }
            } finally {
                s?.close()
                socket = null
            }
        }
    }

    private fun handle(s: MulticastSocket, p: DatagramPacket) {
        val d = p.data
        val len = p.length
        if (len < 12) return
        val flags = u16(d, 2)
        if (flags and 0x8000 != 0) return // c'est une réponse
        val qd = u16(d, 4)
        var pos = 12
        var wantA = false
        var wantAaaa = false
        val target = host
        repeat(qd) {
            val (name, next) = readName(d, pos, len) ?: return
            if (next + 4 > len) return
            val type = u16(d, next)
            pos = next + 4
            if (name.equals(target, ignoreCase = true)) {
                when (type) {
                    TYPE_A, TYPE_ANY -> wantA = true
                    TYPE_AAAA -> wantAaaa = true
                }
            }
        }
        if (!wantA && !wantAaaa) return
        val ip = App.localIp() ?: return
        // Requête « classique » (port source ≠ 5353) : réponse directe avec le même identifiant
        val legacy = p.port != PORT
        val id = if (legacy) u16(d, 0) else 0
        val data = response(id, ip, legacy, nsecOnly = !wantA)
        if (legacy) s.send(DatagramPacket(data, data.size, p.address, p.port))
        else s.send(DatagramPacket(data, data.size, group, PORT))
    }

    /**
     * Construit une réponse : enregistrement A (+ NSEC qui indique qu'il n'y a pas d'IPv6),
     * ou seulement le NSEC pour une question AAAA.
     */
    private fun response(id: Int?, ip: String, legacy: Boolean, nsecOnly: Boolean): ByteArray {
        val out = ByteArrayOutputStream()
        val name = encodeName(host)
        val cls = if (legacy) 1 else 0x8001 // bit « cache flush » en multicast
        val ttl = if (legacy) 10 else 120
        fun w16(v: Int) { out.write(v shr 8 and 0xFF); out.write(v and 0xFF) }
        fun w32(v: Int) { w16(v ushr 16); w16(v and 0xFFFF) }

        w16(id ?: 0)
        w16(0x8400) // réponse, faisant autorité
        w16(if (legacy) 1 else 0)
        w16(1) // une réponse
        w16(0)
        w16(if (nsecOnly) 0 else 1) // NSEC en section additionnelle
        if (legacy) { out.write(name); w16(if (nsecOnly) TYPE_AAAA else TYPE_A); w16(1) }

        val nsec = {
            out.write(name); w16(TYPE_NSEC); w16(cls); w32(ttl)
            w16(name.size + 3); out.write(name); out.write(0); out.write(1); out.write(0x40) // seul type : A
        }
        if (nsecOnly) {
            nsec()
        } else {
            out.write(name); w16(TYPE_A); w16(cls); w32(ttl); w16(4)
            InetAddress.getByName(ip).address.forEach { out.write(it.toInt()) }
            nsec()
        }
        return out.toByteArray()
    }

    private fun encodeName(n: String): ByteArray {
        val out = ByteArrayOutputStream()
        n.trimEnd('.').split('.').forEach { label ->
            val b = label.toByteArray(Charsets.UTF_8)
            out.write(b.size); out.write(b)
        }
        out.write(0)
        return out.toByteArray()
    }

    /** Lit un nom DNS (avec pointeurs de compression). Retourne le nom et la position suivante. */
    private fun readName(d: ByteArray, start: Int, len: Int): Pair<String, Int>? {
        val labels = mutableListOf<String>()
        var pos = start
        var end = -1
        var jumps = 0
        while (true) {
            if (pos >= len) return null
            val l = d[pos].toInt() and 0xFF
            when {
                l == 0 -> { if (end < 0) end = pos + 1; break }
                l and 0xC0 == 0xC0 -> {
                    if (pos + 1 >= len || ++jumps > 10) return null
                    if (end < 0) end = pos + 2
                    pos = ((l and 0x3F) shl 8) or (d[pos + 1].toInt() and 0xFF)
                }
                else -> {
                    if (pos + 1 + l > len) return null
                    labels += String(d, pos + 1, l, Charsets.UTF_8)
                    pos += 1 + l
                }
            }
        }
        return labels.joinToString(".") to end
    }

    private fun u16(d: ByteArray, i: Int) = ((d[i].toInt() and 0xFF) shl 8) or (d[i + 1].toInt() and 0xFF)

    companion object {
        private const val TAG = "LeVeilleur"
        private const val PORT = 5353
        private const val TYPE_A = 1
        private const val TYPE_AAAA = 28
        private const val TYPE_NSEC = 47
        private const val TYPE_ANY = 255
    }
}
