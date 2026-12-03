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
                        // Android hotspot interfaces are often named ap0/wlan1 rather
                        // than the ordinary Wi-Fi wlan0 interface. Enumerate every
                        // non-loopback IPv4 interface so both AP clients and router LANs
                        // are scanned; the scanner validates the prefix and private range.
                        for (peer in Ipv4SubnetScanner.candidates(address, prefixLength)) {
                            if (stopped.get()) break
                            candidates.add(Candidate(peer.host, peer.source))
                        }
                    }
                }
            } catch (error: Exception) {
                Log.w("HotspotIpDiscovery", "Could not enumerate local interfaces", error)
            }

            // Keep the scan bounded: probe one host at a time on this worker pool.
            // The previous fan-out queued 1,000+ jobs and could overwhelm hotspot
            // routing / leave a long queue after the user had already selected a TV.
            for (candidate in candidates) {
                if (stopped.get()) break
                if (probe(candidate, 6467) && !stopped.get()) {
                    onFound(DiscoveredTv("Possible Android TV / Google TV", candidate.host, 6467, TvProtocol.ANDROID_TV_REMOTE_V2))
                    continue
                }
                if (stopped.get()) break
                if (probe(candidate, 8060) && !stopped.get() && RokuRemoteClient.isRoku(candidate.host)) {
                    onFound(DiscoveredTv("Roku TV", candidate.host, 8060, TvProtocol.ROKU_ECP))
                    continue
                }
                if (stopped.get()) break
                val samsungPort = SamsungRemoteClient.detectApiPort(candidate.host)
                if (samsungPort != null && !stopped.get()) {
                    onFound(DiscoveredTv("Samsung Smart TV", candidate.host, samsungPort, TvProtocol.SAMSUNG_TIZEN))
                    continue
                }
                if (stopped.get()) break
                val lgSecure = probe(candidate, 3001)
                val lgPlain = !lgSecure && probe(candidate, 3000)
                val lgPort = LgWebOsRemoteClient.preferredPort(lgSecure, lgPlain)
                if (lgPort != null && !stopped.get()) {
                    onFound(DiscoveredTv("Possible LG webOS TV", candidate.host, lgPort, TvProtocol.LG_WEBOS))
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
