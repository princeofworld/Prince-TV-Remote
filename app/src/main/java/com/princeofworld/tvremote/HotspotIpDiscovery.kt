package com.princeofworld.tvremote

import android.util.Log
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Fallback port discovery for local Wi-Fi and phone-hotspot networks where mDNS is filtered. A reachable port is only a candidate, not proof of Android TV compatibility.
 * It probes a bounded window within each private IPv4 interface subnet for the
 * Android TV Remote v2 pairing port. Network isolation can still prevent discovery.
 */
internal class HotspotIpDiscovery(
    private val onFound: (DiscoveredTv) -> Unit
) {
    private data class Candidate(val host: String, val source: Inet4Address)

    private val stopped = AtomicBoolean(false)
    private val executor = Executors.newFixedThreadPool(32)

    fun start() {
        executor.execute {
            val candidates = linkedSetOf<Candidate>()
            try {
                val interfaces = NetworkInterface.getNetworkInterfaces()
                while (interfaces.hasMoreElements() && !stopped.get()) {
                    val network = interfaces.nextElement()
                    if (!network.isUp || network.isLoopback) continue
                    for (entry in network.interfaceAddresses) {
                        val address = entry.address as? Inet4Address ?: continue
                        if (!address.isSiteLocalAddress || address.isLoopbackAddress) continue

                        val prefixLength = entry.networkPrefixLength.toInt()
                        if (prefixLength !in 16..30) continue

                        val ipValue = java.nio.ByteBuffer.wrap(address.address).int.toLong() and 0xffffffffL
                        val hostBits = 32 - prefixLength
                        val hostCount = (1L shl hostBits) - 2L
                        val mask = (0xffffffffL shl hostBits) and 0xffffffffL
                        val networkValue = ipValue and mask
                        val ownHostOffset = ipValue - networkValue

                        // Scan the full subnet when small; for larger subnets, scan
                        // up to 1,022 nearby hosts instead of only the subnet's first hosts.
                        val scanCount = minOf(hostCount, 1022L)
                        val firstOffset = if (hostCount <= 1022L) {
                            1L
                        } else {
                            (ownHostOffset - 511L).coerceAtLeast(1L)
                                .coerceAtMost(hostCount - scanCount + 1L)
                        }
                        val lastOffset = minOf(hostCount, firstOffset + scanCount - 1L)

                        for (offset in firstOffset..lastOffset) {
                            if (stopped.get()) break
                            if (offset == ownHostOffset) continue
                            val candidateValue = networkValue + offset
                            val bytes = java.nio.ByteBuffer.allocate(4)
                                .putInt(candidateValue.toInt()).array()
                            val candidate = java.net.InetAddress.getByAddress(bytes).hostAddress ?: continue
                            candidates.add(Candidate(candidate, address))
                        }
                    }
                }
            } catch (error: Exception) {
                Log.w("HotspotIpDiscovery", "Could not enumerate local interfaces", error)
            }

            for (candidate in candidates) {
                if (stopped.get()) break
                executor.execute {
                    if (stopped.get()) return@execute
                    if (probe(candidate, 6467) && !stopped.get()) {
                        onFound(DiscoveredTv("Possible Android TV / Google TV", candidate.host, 6467, TvProtocol.ANDROID_TV_REMOTE_V2))
                    } else if (probe(candidate, 8060) && !stopped.get() && RokuRemoteClient.isRoku(candidate.host)) {
                        onFound(DiscoveredTv("Roku TV", candidate.host, 8060, TvProtocol.ROKU_ECP))
                    } else {
                        val samsungSecure = probe(candidate, 8002)
                        val samsungPlain = !samsungSecure && probe(candidate, 8001)
                        val samsungPort = SamsungRemoteClient.preferredApiPort(samsungSecure, samsungPlain)
                        if (samsungPort != null && !stopped.get() && SamsungRemoteClient.isSamsung(candidate.host)) {
                            onFound(DiscoveredTv("Samsung Smart TV", candidate.host, samsungPort, TvProtocol.SAMSUNG_TIZEN))
                        } else {
                            val lgSecure = probe(candidate, 3001)
                            val lgPlain = !lgSecure && probe(candidate, 3000)
                            val lgPort = LgWebOsRemoteClient.preferredPort(lgSecure, lgPlain)
                            if (lgPort != null && !stopped.get()) {
                                onFound(DiscoveredTv("Possible LG webOS TV", candidate.host, lgPort, TvProtocol.LG_WEBOS))
                            }
                        }
                    }
                }
            }
        }
    }

    private fun probe(candidate: Candidate, port: Int): Boolean {
        val socket = Socket()
        return try {
            socket.bind(InetSocketAddress(candidate.source, 0))
            socket.connect(InetSocketAddress(candidate.host, port), 400)
            true
        } catch (_: Exception) {
            false
        } finally {
            runCatching { socket.close() }
        }
    }

    fun stop() {
        if (stopped.compareAndSet(false, true)) {
            executor.shutdownNow()
            runCatching { executor.awaitTermination(500, TimeUnit.MILLISECONDS) }
        }
    }
}
