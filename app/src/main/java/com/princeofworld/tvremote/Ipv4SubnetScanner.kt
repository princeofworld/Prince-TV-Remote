package com.princeofworld.tvremote

import java.net.Inet4Address
import java.net.InetAddress

/**
 * Builds a bounded list of peer addresses on the local IPv4 subnet.
 * The local interface address is excluded. Large subnets are sampled around
 * the phone's own address to avoid scanning thousands of unrelated hosts.
 */
internal object Ipv4SubnetScanner {
    data class Candidate(val host: String, val source: Inet4Address)

    fun candidates(address: Inet4Address, prefixLength: Int): List<Candidate> {
        if (prefixLength !in 16..30 || !address.isSiteLocalAddress || address.isLoopbackAddress) {
            return emptyList()
        }

        val ipValue = java.nio.ByteBuffer.wrap(address.address).int.toLong() and 0xffffffffL
        val hostBits = 32 - prefixLength
        val hostCount = (1L shl hostBits) - 2L
        val mask = (0xffffffffL shl hostBits) and 0xffffffffL
        val networkValue = ipValue and mask
        val ownHostOffset = ipValue - networkValue
        val scanCount = minOf(hostCount, 1022L)
        val firstOffset = if (hostCount <= 1022L) {
            1L
        } else {
            (ownHostOffset - 511L).coerceAtLeast(1L)
                .coerceAtMost(hostCount - scanCount + 1L)
        }
        val lastOffset = minOf(hostCount, firstOffset + scanCount - 1L)

        return (firstOffset..lastOffset)
            .filter { it != ownHostOffset }
            .mapNotNull { offset ->
                val bytes = java.nio.ByteBuffer.allocate(4)
                    .putInt((networkValue + offset).toInt()).array()
                val host = InetAddress.getByAddress(bytes).hostAddress ?: return@mapNotNull null
                Candidate(host, address)
            }
    }
}
