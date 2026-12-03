package com.princeofworld.tvremote

import android.util.Log
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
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
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun start() {
        scope.launch {
            val candidates = linkedSetOf<Candidate>()
            try {
                val interfaces = NetworkInterface.getNetworkInterfaces()
                while (interfaces.hasMoreElements() && !stopped.get()) {
                    val network = interfaces.nextElement()
                    if (!network.isUp || network.isLoopback) continue
                    for (entry in network.interfaceAddresses) {
                        val address = entry.address as? Inet4Address ?: continue
                        if (!address.isSiteLocalAddress || address.isLoopbackAddress) continue
                        for (peer in Ipv4SubnetScanner.candidates(address, entry.networkPrefixLength.toInt())) {
                            if (stopped.get()) break
                            candidates.add(Candidate(peer.host, peer.source))
                        }
                    }
                }
            } catch (error: Exception) {
                Log.w("HotspotIpDiscovery", "Could not enumerate local interfaces", error)
            }
            val concurrency = Semaphore(24)
            candidates.map { candidate ->
                async { concurrency.withPermit { if (!stopped.get()) probeCandidate(candidate) } }
            }.awaitAll()
        }
    }

    private fun probeCandidate(candidate: Candidate) {
        if (stopped.get()) return
        if (probe(candidate, 5555)) {
            Log.d("HotspotIpDiscovery", "ADB port open on ${candidate.host}; checking TV Remote service separately")
        }
        if (probe(candidate, 6466) && !stopped.get()) {
            onFound(DiscoveredTv("Previously paired Android TV / Google TV", candidate.host, 6466, TvProtocol.ANDROID_TV_REMOTE_V2))
            return
        }
        if (probe(candidate, 6467) && !stopped.get()) {
            onFound(DiscoveredTv("Possible Android TV / Google TV", candidate.host, 6467, TvProtocol.ANDROID_TV_REMOTE_V2))
            return
        }
        if (stopped.get()) return
        if (probe(candidate, 8060) && !stopped.get() && RokuRemoteClient.isRoku(candidate.host)) {
            onFound(DiscoveredTv("Roku TV", candidate.host, 8060, TvProtocol.ROKU_ECP))
            return
        }
        if (stopped.get()) return
        val samsungPort = SamsungRemoteClient.detectApiPort(candidate.host)
        if (samsungPort != null && !stopped.get()) {
            onFound(DiscoveredTv("Samsung Smart TV", candidate.host, samsungPort, TvProtocol.SAMSUNG_TIZEN))
            return
        }
        if (stopped.get()) return
        val lgSecure = probe(candidate, 3001)
        val lgPlain = !lgSecure && probe(candidate, 3000)
        val lgPort = LgWebOsRemoteClient.preferredPort(lgSecure, lgPlain)
        if (lgPort != null && !stopped.get()) {
            onFound(DiscoveredTv("Possible LG webOS TV", candidate.host, lgPort, TvProtocol.LG_WEBOS))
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
            scope.cancel()
        }
    }
}
