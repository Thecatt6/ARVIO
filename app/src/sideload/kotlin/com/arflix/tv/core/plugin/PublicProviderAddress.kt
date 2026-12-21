package com.arflix.tv.core.plugin

import java.net.InetAddress

/** Conservative public unicast filter for strict provider fetches, excluding special-use ranges. */
internal fun isPublicProviderAddress(address: InetAddress): Boolean {
    val bytes = address.address.map { it.toInt() and 0xff }
    if (bytes.size == 4) {
        val (a, b, c) = bytes
        return !(a == 0 || a == 10 || a == 127 || a >= 224 ||
            (a == 100 && b in 64..127) || (a == 169 && b == 254) ||
            (a == 172 && b in 16..31) ||
            (a == 192 && (b == 168 || (b == 0 && c in listOf(0, 2)) || (b == 88 && c == 99))) ||
            (a == 198 && (b in 18..19 || (b == 51 && c == 100))) ||
            (a == 203 && b == 0 && c == 113))
    }
    if (bytes.size == 16) {
        val first = bytes[0] * 256 + bytes[1]
        val second = bytes[2] * 256 + bytes[3]
        val third = bytes[4] * 256 + bytes[5]
        return first in 0x2000..0x3fff && first != 0x2002 && first != 0x3fff &&
            !(first == 0x2001 && (second < 0x0200 || second == 0x0db8)) &&
            !(first == 0x2620 && second == 0x004f && third == 0)
    }
    return false
}
