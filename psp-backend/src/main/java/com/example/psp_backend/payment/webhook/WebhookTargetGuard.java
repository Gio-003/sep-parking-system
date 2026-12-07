package com.example.psp_backend.payment.webhook;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Locale;

/**
 * Zaštita od SSRF-a za webhook URL-ove. Host se razrešava, i svaka dobijena adresa mora biti
 * javna: odbijaju se loopback, privatne (10/8, 172.16/12, 192.168/16, 100.64/10, fc00::/7),
 * link-local (169.254/16, fe80::/10, uključujući cloud metadata 169.254.169.254), "bilo koja"
 * (0.0.0.0, ::), multicast i broadcast, i IPv4 adrese upakovane u IPv6.
 * <p>
 * Proverava se i pri čuvanju URL-a i pri svakom slanju; slanje ide baš na adresu koju je
 * provera vratila ({@link #resolve}), da DNS između provere i konekcije ne može da vrati drugu
 * (DNS rebinding). {@code psp.webhook.allow-private-hosts=true} (samo dev profil) isključuje
 * proveru adrese, jer parking lokalno radi na localhost-u.
 */
@Component
public class WebhookTargetGuard {

    /** razrešavanje imena; testovi ga zamenjuju */
    public interface Resolver {
        InetAddress[] resolve(String host) throws UnknownHostException;
    }

    public static class RejectedTargetException extends Exception {
        public RejectedTargetException(String message) {
            super(message, null, false, false);
        }
    }

    private final boolean allowPrivateHosts;
    private final Resolver resolver;

    @Autowired
    public WebhookTargetGuard(WebhookProperties properties) {
        this(properties.allowPrivateHosts(), InetAddress::getAllByName);
    }

    public WebhookTargetGuard(boolean allowPrivateHosts, Resolver resolver) {
        this.allowPrivateHosts = allowPrivateHosts;
        this.resolver = resolver;
    }

    public boolean allowsPrivateHosts() {
        return allowPrivateHosts;
    }

    /** adresa na koju se sme poslati za URL (http/https sa hostom); inače izuzetak sa razlogom */
    public InetAddress resolve(URI uri) throws RejectedTargetException {
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) {
            throw new RejectedTargetException("nedozvoljena šema");
        }
        String host = uri.getHost();
        if (host == null || host.isEmpty()) {
            throw new RejectedTargetException("nema hosta");
        }
        return resolveHost(host)[0];
    }

    /**
     * Sve adrese hosta, ako su sve dozvoljene; inače izuzetak. HTTP klijent webhook-a se
     * konektuje samo na adrese koje vrati ova metoda (pinovanje).
     */
    public InetAddress[] resolveHost(String host) throws RejectedTargetException {
        if (host.startsWith("[") && host.endsWith("]")) {
            host = host.substring(1, host.length() - 1);
        }
        InetAddress[] addresses;
        try {
            addresses = resolver.resolve(host);
        } catch (UnknownHostException e) {
            throw new RejectedTargetException("host se ne može razrešiti");
        }
        if (addresses == null || addresses.length == 0) {
            throw new RejectedTargetException("host se ne može razrešiti");
        }
        if (!allowPrivateHosts) {
            // sve adrese moraju biti javne: inače bi DNS sa više zapisa mogao da podmetne internu
            for (InetAddress a : addresses) {
                if (!isPublic(a)) {
                    throw new RejectedTargetException("nedozvoljena adresa");
                }
            }
        }
        return addresses.clone();
    }

    static boolean isPublic(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isMulticastAddress()) {
            return false;
        }
        byte[] b = address.getAddress();
        if (address instanceof Inet4Address) {
            return isPublicV4(b);
        }
        if (address instanceof Inet6Address) {
            int first = b[0] & 0xff;
            if ((first & 0xfe) == 0xfc) {               // fc00::/7 (ULA)
                return false;
            }
            if (first == 0xfe && (b[1] & 0xc0) == 0xc0) { // fec0::/10 (stari site-local)
                return false;
            }
            if (isMappedOrCompatibleV4(b)) {            // ::ffff:a.b.c.d i ::a.b.c.d
                return isPublicV4(List.of(b[12], b[13], b[14], b[15]));
            }
            if ((b[0] & 0xff) == 0x20 && (b[1] & 0xff) == 0x02) { // 2002::/16 (6to4) nosi IPv4 adresu
                return isPublicV4(List.of(b[2], b[3], b[4], b[5]));
            }
            return true;
        }
        return false;
    }

    private static boolean isPublicV4(List<Byte> bytes) {
        return isPublicV4(new byte[]{bytes.get(0), bytes.get(1), bytes.get(2), bytes.get(3)});
    }

    private static boolean isPublicV4(byte[] b) {
        int a0 = b[0] & 0xff;
        int a1 = b[1] & 0xff;
        if (a0 == 0 || a0 == 10 || a0 == 127) {
            return false;                                // 0/8, 10/8, 127/8
        }
        if (a0 == 100 && a1 >= 64 && a1 <= 127) {
            return false;                                // 100.64/10 (CGNAT)
        }
        if (a0 == 169 && a1 == 254) {
            return false;                                // link-local, cloud metadata
        }
        if (a0 == 172 && a1 >= 16 && a1 <= 31) {
            return false;
        }
        if (a0 == 192 && a1 == 168) {
            return false;
        }
        if (a0 == 192 && a1 == 0 && (b[2] & 0xff) == 0) {
            return false;                                // 192.0.0/24 (IETF)
        }
        if (a0 == 198 && (a1 == 18 || a1 == 19)) {
            return false;                                // 198.18/15 (benchmark)
        }
        return a0 < 224;                                 // multicast, rezervisano, broadcast
    }

    private static boolean isMappedOrCompatibleV4(byte[] b) {
        for (int i = 0; i < 10; i++) {
            if (b[i] != 0) {
                return false;
            }
        }
        boolean mapped = (b[10] & 0xff) == 0xff && (b[11] & 0xff) == 0xff;
        boolean compatible = b[10] == 0 && b[11] == 0;
        return mapped || compatible;
    }
}
