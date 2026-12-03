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
    private val executor = Executors.newFixedThreadPool(128)

    /** Fast, protocol-targeted scan used only for restoring an already paired TV. */
    fun startFor(protocol: TvProtocol) {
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
                        Ipv4SubnetScanner.candidates(address, entry.networkPrefixLength.toInt())
                            .forEach { if (!stopped.get()) candidates.add(Candidate(it.host, it.source)) }
                    }
                }
            } catch (error: Exception) {
                Log.w("HotspotIpDiscovery", "Could not enumerate local interfaces", error)
            }

            val completion = java.util.concurrent.ExecutorCompletionService<Unit>(executor)
            var submitted = 0
            for (candidate in candidates) {
                if (stopped.get()) break
                completion.submit {
                    if (stopped.get()) return@submit
                    val ports = when (protocol) {
                        TvProtocol.ANDROID_TV_REMOTE_V2 -> listOf(6467)
                        TvProtocol.SAMSUNG_TIZEN -> listOf(8002, 8001)
                        TvProtocol.LG_WEBOS -> listOf(3001, 3000)
                        TvProtocol.ROKU_ECP -> listOf(8060)
                    }
                    val port = ports.firstOrNull { probe(candidate, it) } ?: return@submit
                    if (stopped.get()) return@submit
                    val tv = when (protocol) {
                        TvProtocol.ANDROID_TV_REMOTE_V2 -> DiscoveredTv("Android / Google TV", candidate.host, port, protocol)
                        TvProtocol.SAMSUNG_TIZEN -> DiscoveredTv("Samsung Smart TV", candidate.host, port, protocol)
                        TvProtocol.LG_WEBOS -> DiscoveredTv("LG webOS TV", candidate.host, port, protocol)
                        TvProtocol.ROKU_ECP -> {
                            if (!RokuRemoteClient.isRoku(candidate.host)) return@submit
                            DiscoveredTv("Roku TV", candidate.host, port, protocol)
                        }
                    }
                    if (!stopped.get()) onFound(tv)
                }
                submitted++
            }
            repeat(submitted) {
                if (!stopped.get()) runCatching { completion.take().get() }
            }
        }
    }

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

            // Probe in bounded parallel batches: fast enough for a /24 hotspot,
            // without enqueuing a thousand tasks or starving the discovery worker.
            val completion = java.util.concurrent.ExecutorCompletionService<Unit>(executor)
            val iterator = candidates.iterator()
            while (iterator.hasNext() && !stopped.get()) {
                var submitted = 0
                while (iterator.hasNext() && submitted < 24 && !stopped.get()) {
                    val candidate = iterator.next()
                    completion.submit {
                        if (stopped.get()) return@submit
                        if (probe(candidate, 6467) && !stopped.get()) {
                            onFound(DiscoveredTv("Possible Android TV / Google TV", candidate.host, 6467, TvProtocol.ANDROID_TV_REMOTE_V2))
                            return@submit
                        }
                        if (stopped.get()) return@submit
                        if (probe(candidate, 8060) && !stopped.get() && RokuRemoteClient.isRoku(candidate.host)) {
                            onFound(DiscoveredTv("Roku TV", candidate.host, 8060, TvProtocol.ROKU_ECP))
                            return@submit
                        }
                        if (stopped.get()) return@submit
                        val samsungPort = SamsungRemoteClient.detectApiPort(candidate.host)
                        if (samsungPort != null && !stopped.get()) {
                            onFound(DiscoveredTv("Samsung Smart TV", candidate.host, samsungPort, TvProtocol.SAMSUNG_TIZEN))
                            return@submit
                        }
                        if (stopped.get()) return@submit
                        val lgSecure = probe(candidate, 3001)
                        val lgPlain = !lgSecure && probe(candidate, 3000)
                        val lgPort = LgWebOsRemoteClient.preferredPort(lgSecure, lgPlain)
                        if (lgPort != null && !stopped.get()) {
                            onFound(DiscoveredTv("Possible LG webOS TV", candidate.host, lgPort, TvProtocol.LG_WEBOS))
                        }
                    }
                    submitted++
                }
                repeat(submitted) {
                    if (!stopped.get()) runCatching { completion.take().get() }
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
