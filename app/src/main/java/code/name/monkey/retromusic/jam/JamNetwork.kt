package code.name.monkey.retromusic.jam

import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface

object JamNetwork {

    /** Tailscale gives its devices addresses in 100.64.0.0/10. */
    fun isTailscale(address: InetAddress): Boolean {
        val bytes = address.address
        return address is Inet4Address && bytes[0].toInt() == 100 && (bytes[1].toInt() and 0xC0) == 64
    }

    /** [remote] is the host's choice to also let guests in through Tailscale. */
    fun isAllowed(address: InetAddress, remote: Boolean): Boolean =
        isLocal(address) || (remote && isTailscale(address))

    /** The phone's own Tailscale address: on the VPN, as mobile networks use the same range. */
    fun pickTailscale(candidates: List<Pair<String, InetAddress>>): InetAddress? =
        candidates.firstOrNull { (name, address) ->
            name.startsWith("tun") && isTailscale(address)
        }?.second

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

    private fun addresses() = NetworkInterface.getNetworkInterfaces().toList()
        .filter { it.isUp }
        .flatMap { iface -> iface.inetAddresses.toList().map { iface.name to it } }

    fun localAddress(): InetAddress? = runCatching { pick(addresses()) }.getOrNull()

    fun tailscaleAddress(): InetAddress? = runCatching { pickTailscale(addresses()) }.getOrNull()
}
