package com.princeofworld.tvremote

/** Strict dotted-decimal IPv4 validation; never resolves hostnames or performs DNS lookups. */
internal object TvIpAddressValidator {
    fun isValidIpv4(input: String): Boolean {
        val parts = input.trim().split('.')
        if (parts.size != 4) return false
        return parts.all { part ->
            part.isNotEmpty() &&
                (part.length == 1 || part[0] != '0') &&
                part.all(Char::isDigit) &&
                part.toIntOrNull()?.let { it in 0..255 } == true
        }
    }
}
