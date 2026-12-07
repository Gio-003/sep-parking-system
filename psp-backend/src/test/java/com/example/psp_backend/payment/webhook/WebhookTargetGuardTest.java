package com.example.psp_backend.payment.webhook;

import com.example.psp_backend.payment.webhook.WebhookTargetGuard.RejectedTargetException;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WebhookTargetGuardTest {

    private static InetAddress ip(String literal) throws UnknownHostException {
        return InetAddress.getByName(literal);
    }

    @Test
    void privatneLoopbackILinkLocalAdreseNisuJavne() throws Exception {
        for (String a : new String[]{"127.0.0.1", "127.1.2.3", "10.0.0.5", "172.16.0.1", "172.31.255.255",
                "192.168.1.10", "169.254.169.254", "100.64.0.1", "0.0.0.0", "224.0.0.1", "255.255.255.255",
                "198.18.0.1", "192.0.0.8", "::1", "::", "fe80::1", "fc00::1", "fd12:3456::1", "fec0::1",
                "::ffff:127.0.0.1", "::ffff:10.0.0.1", "::ffff:169.254.169.254", "2002:7f00:0001::1"}) {
            assertThat(WebhookTargetGuard.isPublic(ip(a))).as(a).isFalse();
        }
    }

    @Test
    void javneAdreseProlaze() throws Exception {
        for (String a : new String[]{"8.8.8.8", "93.184.216.34", "203.0.113.10", "172.32.0.1", "100.128.0.1",
                "2001:4860:4860::8888", "::ffff:8.8.8.8"}) {
            assertThat(WebhookTargetGuard.isPublic(ip(a))).as(a).isTrue();
        }
    }

    @Test
    void sveRazreseneAdreseMorajuBitiJavne() {
        WebhookTargetGuard guard = new WebhookTargetGuard(false,
                host -> new InetAddress[]{ip("8.8.8.8"), ip("10.0.0.1")});
        assertThatThrownBy(() -> guard.resolve(URI.create("https://parking.test/hook")))
                .isInstanceOf(RejectedTargetException.class).hasMessage("nedozvoljena adresa");
    }

    @Test
    void vracaAdresuKojuJeProverio() throws Exception {
        WebhookTargetGuard guard = new WebhookTargetGuard(false, host -> new InetAddress[]{ip("203.0.113.10")});
        assertThat(guard.resolve(URI.create("https://parking.test/hook"))).isEqualTo(ip("203.0.113.10"));
    }

    @Test
    void nerazresivHostIPogresnaSemaSeOdbijaju() {
        WebhookTargetGuard guard = new WebhookTargetGuard(true, host -> {
            throw new UnknownHostException(host);
        });
        assertThatThrownBy(() -> guard.resolve(URI.create("http://nema.test/hook")))
                .hasMessage("host se ne može razrešiti");
        assertThatThrownBy(() -> guard.resolve(URI.create("ftp://8.8.8.8/hook"))).hasMessage("nedozvoljena šema");
    }

    @Test
    void devDozvoljavaLoopback() throws Exception {
        WebhookTargetGuard dev = new WebhookTargetGuard(true, InetAddress::getAllByName);
        assertThat(dev.resolve(URI.create("http://127.0.0.1:8085/hook")).isLoopbackAddress()).isTrue();
        assertThat(dev.resolve(URI.create("http://[::1]:8085/hook")).isLoopbackAddress()).isTrue();
        WebhookTargetGuard prod = new WebhookTargetGuard(false, InetAddress::getAllByName);
        assertThatThrownBy(() -> prod.resolve(URI.create("http://[::1]:8085/hook"))).hasMessage("nedozvoljena adresa");
    }
}
