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
 * Fallback discovery for phone-hotspot networks where multicast/mDNS is filtered.
 * It probes only the /24 containing a private IPv4 address assigned to this phone
 * and reports hosts exposing the Android TV Remote v2 pairing port.
 */
internal class HotspotIpDiscovery(
    private val onFound: (DiscoveredTv) -> Unit
) {
    private val stopped = AtomicBoolean(false)
    private val executor = Executors.newFixedThreadPool(32)

    fun start() {
        executor.execute {
            val candidates = linkedSetOf<String>()
            try {
                val interfaces = NetworkInterface.getNetworkInterfaces()
                while (interfaces.hasMoreElements() && !stopped.get()) {
                    val network = interfaces.nextElement()
                    if (!network.isUp || network.isLoopback) continue
                    val addresses = network.interfaceAddresses
                    for (entry in addresses) {
                        val address = entry.address as? Inet4Address ?: continue
                        if (!address.isSiteLocalAddress || address.isLoopbackAddress) continue
                        val prefixLength = entry.networkPrefixLength.toInt()
                        if (prefixLength !in 16..30) continue
                        val ipValue = java.nio.ByteBuffer.wrap(address.address).int
                        val mask = (-1 shl (32 - prefixLength))
                        val networkValue = ipValue and mask
                        val hostCount = (1L shl (32 - prefixLength)) - 2L
                        // Probe the actual interface subnet, but cap work on unusually large LANs.
                        val boundedCount = minOf(hostCount, 1022L)
                        for (offset in 1L..boundedCount) {
                            val candidateValue = networkValue + offset.toInt()
                            val candidate = java.net.InetAddress.getByAddress(
                                java.nio.ByteBuffer.allocate(4).putInt(candidateValue).array()
                            ).hostAddress ?: continue
                            if (candidate != address.hostAddress) candidates.add(candidate)
                        }
                    }
                }
            } catch (error: Exception) {
                Log.w("HotspotIpDiscovery", "Could not enumerate local interfaces", error)
            }

            for (ip in candidates) {
                if (stopped.get()) break
                executor.execute {
                    if (stopped.get()) return@execute
                    val socket = Socket()
                    try {
                        socket.connect(InetSocketAddress(ip, 6467), 350)
                        if (!stopped.get()) onFound(DiscoveredTv("Android TV ($ip)", ip, 6467))
                    } catch (_: Exception) {
                        // Port closed or host unreachable.
                    } finally {
                        runCatching { socket.close() }
                    }
                }
            }
        }
    }

    fun stop() {
        if (stopped.compareAndSet(false, true)) {
            executor.shutdownNow()
            runCatching { executor.awaitTermination(500, TimeUnit.MILLISECONDS) }
        }
    }
}
