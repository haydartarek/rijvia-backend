package com.readyroad.readyroadbackend.config;

import jakarta.servlet.http.HttpServletRequest;
import java.net.InetAddress;
import java.util.regex.Pattern;

/**
 * Resolves the caller's address for rate limiting.
 *
 * <p>The backend is only reachable through the Caddy proxy and the Next.js
 * server, both on private addresses. A forwarded address is trusted only when
 * the direct peer is a private, loopback or link-local address; anything else
 * could be a client forging the header.
 */
final class ClientIpResolver {

    private static final Pattern IP_LITERAL = Pattern.compile("^[0-9a-fA-F:.]{3,45}$");

    private ClientIpResolver() {
    }

    static String resolve(HttpServletRequest request) {
        String peer = request.getRemoteAddr();
        if (peer == null || peer.isBlank()) {
            return "unknown";
        }
        if (!isPrivatePeer(peer)) {
            return peer;
        }
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded == null || forwarded.isBlank()) {
            return peer;
        }
        String first = forwarded.split(",", 2)[0].trim();
        return IP_LITERAL.matcher(first).matches() ? first : peer;
    }

    private static boolean isPrivatePeer(String address) {
        try {
            if (!IP_LITERAL.matcher(address).matches()) {
                return false;
            }
            InetAddress parsed = InetAddress.getByName(address);
            return parsed.isLoopbackAddress() || parsed.isSiteLocalAddress() || parsed.isLinkLocalAddress()
                    || isUniqueLocalIpv6(parsed);
        } catch (Exception ex) {
            return false;
        }
    }

    private static boolean isUniqueLocalIpv6(InetAddress address) {
        byte[] bytes = address.getAddress();
        return bytes.length == 16 && (bytes[0] & 0xFE) == 0xFC;
    }
}
