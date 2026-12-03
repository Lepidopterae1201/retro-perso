package code.name.monkey.retromusic.jam

import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface

object JamNetwork {

    /** Guests must be on the local network (or the phone's hotspot). */
    fun isLocal(address: InetAddress): Boolean =
        address.isSiteLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress

    /** Picks the address to show to guests: Wi-Fi or hotspot, never mobile data or a VPN. */
    fun pick(candidates: List<Pair<String, InetAddress>>): InetAddress? =
        candidates
            .filter { (name, address) ->
                address is Inet4Address && address.isSiteLocalAddress &&
                    listOf("rmnet", "tun", "ccmni", "dummy").none { name.startsWith(it) }
            }
            .minByOrNull { (name, _) ->
                if (listOf("wlan", "swlan", "ap").any { name.startsWith(it) }) 0 else 1
            }
            ?.second

    fun localAddress(): InetAddress? = runCatching {
        pick(
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp }
                .flatMap { iface -> iface.inetAddresses.toList().map { iface.name to it } }
        )
    }.getOrNull()
}
