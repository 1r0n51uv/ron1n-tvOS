package it.ron1n.tvos.core.net

import okhttp3.Dns
import java.net.Inet4Address
import java.net.InetAddress

/**
 * Mette gli indirizzi IPv4 prima degli IPv6: sulle reti con IPv6 rotto evita attese di decine di
 * secondi (preso da ron1n-tv, `core/network/IPv4FirstDns.kt`).
 */
class IPv4FirstDns(private val delegate: Dns = Dns.SYSTEM) : Dns {
    override fun lookup(hostname: String): List<InetAddress> = delegate.lookup(hostname).sortedBy { if (it is Inet4Address) 0 else 1 }
}
