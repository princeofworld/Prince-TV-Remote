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
    private val stopped = AtomicBoolean(false)
    private val executor = Executors.newFixedThreadPool(32)

    fun start() {
        executor.execute {
            val candidates = linkedMapOf<String, Ipv4SubnetScanner.Candidate>()
            try {
                val interfaces = NetworkInterface.getNetworkInterfaces()
                while (interfaces.hasMoreElements() && !stopped.get()) {
                    val network = interfaces.nextElement()
                    if (!network.isUp || network.isLoopback) continue
                    for (entry in network.interfaceAddresses) {
                        val address = entry.address as? Inet4Address ?: continue
                        Ipv4SubnetScanner.candidates(address, entry.networkPrefixLength.toInt())
                            .forEach { candidate -> candidates.putIfAbsent(candidate.host, candidate) }
                    }
                }
            } catch (error: Exception) {
                Log.w("HotspotIpDiscovery", "Could not enumerate local interfaces", error)
            }

            for (candidate in candidates.values) {
                if (stopped.get()) break
                executor.execute {
                    if (stopped.get()) return@execute
                    if (probe(candidate, 6467) && !stopped.get()) {
                        onFound(DiscoveredTv("Possible Android TV / Google TV", candidate.host, 6467, TvProtocol.ANDROID_TV_REMOTE_V2))
                    } else if (probe(candidate, 8060) && !stopped.get() && RokuRemoteClient.isRoku(candidate.host)) {
                        onFound(DiscoveredTv("Roku TV", candidate.host, 8060, TvProtocol.ROKU_ECP))
                    } else if ((probe(candidate, 8001) || probe(candidate, 8002)) && !stopped.get() && SamsungRemoteClient.isSamsung(candidate.host)) {
                        onFound(DiscoveredTv("Samsung Smart TV", candidate.host, 8001, TvProtocol.SAMSUNG_TIZEN))
                    } else if ((probe(candidate, 3001) || probe(candidate, 3000)) && !stopped.get()) {
                        onFound(DiscoveredTv("Possible LG webOS TV", candidate.host, 3001, TvProtocol.LG_WEBOS))
                    }
                }
            }
        }
    }

    private fun probe(candidate: Ipv4SubnetScanner.Candidate, port: Int): Boolean {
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
