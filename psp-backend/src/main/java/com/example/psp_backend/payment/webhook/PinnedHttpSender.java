package com.example.psp_backend.payment.webhook;

import com.example.psp_backend.payment.webhook.WebhookTargetGuard.RejectedTargetException;
import org.apache.hc.client5.http.DnsResolver;
import org.apache.hc.client5.http.classic.methods.HttpPost;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.client5.http.ssl.TlsSocketStrategy;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.io.entity.ByteArrayEntity;
import org.apache.hc.core5.http.protocol.HttpContext;
import org.apache.hc.core5.util.Timeout;

import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import java.io.Closeable;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.InetAddress;
import java.net.Socket;
import java.net.URI;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * HTTP POST za webhook preko Apache HttpClient 5, sa sopstvenim {@link DnsResolver}-om: on
 * razrešava host kroz {@link WebhookTargetGuard} (ista SSRF provera kao pri čuvanju URL-a) i
 * klijentu vraća samo proverene adrese, pa se konekcija otvara isključivo ka njima (pinovanje;
 * DNS rebinding ne prolazi). Za https se TLS radi nad tom konekcijom sa SNI i proverom
 * sertifikata za ime iz URL-a.
 * <p>
 * Preusmerenja se ne prate (3xx je neuspeh), automatska ponavljanja su isključena (raspored
 * ponavljanja vodi dispečer), kolačići i sistemski proxy se ne koriste. Ukupan rok pokriva
 * konekciju i čekanje odgovora; po isteku se zahtev prekida.
 */
public class PinnedHttpSender implements Closeable {

    /** ishod slanja; {@code status} je -1 kad odgovor nije stigao */
    public record Response(int status, String error) {
        public boolean is2xx() {
            return status >= 200 && status < 300;
        }
    }

    /** host koji guard ne dozvoljava; nosi razlog za lastResult */
    static final class RejectedHostException extends UnknownHostException {
        RejectedHostException(String reason) {
            super(reason);
        }
    }

    private static final ContentType JSON = ContentType.create("application/json");
    private static final Timeout CONNECT_TIMEOUT = Timeout.ofSeconds(5);

    private final ScheduledExecutorService watchdog;
    private final PoolingHttpClientConnectionManager connections;
    private final CloseableHttpClient client;

    public PinnedHttpSender(WebhookTargetGuard guard, ScheduledExecutorService watchdog, SSLSocketFactory tls) {
        this(guard, watchdog, tls, 100, 20);
    }

    /**
     * @param maxPerRoute najviše konekcija ka jednom host:port; mora biti bar koliko i niti
     *                    dispečera, da više klijenata na istom hostu ne čeka jedan drugog
     */
    public PinnedHttpSender(WebhookTargetGuard guard, ScheduledExecutorService watchdog, SSLSocketFactory tls,
                            int maxTotal, int maxPerRoute) {
        this.watchdog = watchdog;
        this.connections = PoolingHttpClientConnectionManagerBuilder.create()
                .setDnsResolver(new GuardedDnsResolver(guard))
                .setTlsSocketStrategy(new HostnameVerifyingTls(tls))
                .setDefaultConnectionConfig(ConnectionConfig.custom()
                        .setConnectTimeout(CONNECT_TIMEOUT)
                        .setTimeToLive(Timeout.ofMinutes(1))
                        .build())
                .setMaxConnTotal(maxTotal)
                .setMaxConnPerRoute(maxPerRoute)
                .build();
        this.client = HttpClients.custom()
                .setConnectionManager(connections)
                .disableRedirectHandling()
                .disableAutomaticRetries()
                .disableCookieManagement()
                .disableAuthCaching()
                .setUserAgent("psp-webhook/1.0")
                .build();
    }

    public Response post(URI uri, Map<String, String> headers, byte[] body, Duration timeout) {
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) {
            return new Response(-1, "nedozvoljena šema");
        }
        HttpPost request = new HttpPost(uri);
        headers.forEach((name, value) -> {
            if (name.indexOf('\r') >= 0 || name.indexOf('\n') >= 0 || value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0) {
                throw new IllegalArgumentException("Neispravno zaglavlje");
            }
            request.setHeader(name, value);
        });
        request.setEntity(new ByteArrayEntity(body, JSON));
        Timeout total = Timeout.of(timeout);
        request.setConfig(RequestConfig.custom()
                .setConnectionRequestTimeout(total)
                .setResponseTimeout(total)
                .build());

        long deadline = System.nanoTime() + timeout.toNanos();
        ScheduledFuture<?> kill = watchdog.schedule(request::cancel, timeout.toMillis(), TimeUnit.MILLISECONDS);
        try {
            return new Response(client.execute(request, response -> response.getCode()), null);
        } catch (RejectedHostException e) {
            return new Response(-1, e.getMessage());
        } catch (InterruptedIOException e) {   // SocketTimeoutException, ConnectTimeoutException, prekid po roku
            return new Response(-1, "timeout");
        } catch (IOException e) {
            return new Response(-1, System.nanoTime() >= deadline ? "timeout" : "greška u konekciji");
        } catch (RuntimeException e) {
            return new Response(-1, "neispravan odgovor");
        } finally {
            kill.cancel(false);
        }
    }

    @Override
    public void close() throws IOException {
        client.close();
    }

    /** razrešavanje kroz SSRF proveru; vraća samo proverene adrese */
    private record GuardedDnsResolver(WebhookTargetGuard guard) implements DnsResolver {

        @Override
        public InetAddress[] resolve(String host) throws UnknownHostException {
            try {
                return guard.resolveHost(host);
            } catch (RejectedTargetException e) {
                throw new RejectedHostException(e.getMessage());
            }
        }

        @Override
        public String resolveCanonicalHostname(String host) throws UnknownHostException {
            return host;   // kanonsko ime se ne traži (nije potrebno, i bio bi dodatni DNS upit)
        }
    }

    /** TLS nad već otvorenom (pinovanom) konekcijom: SNI i provera sertifikata za ime iz URL-a */
    private record HostnameVerifyingTls(SSLSocketFactory factory) implements TlsSocketStrategy {

        @Override
        public SSLSocket upgrade(Socket socket, String target, int port, Object attachment, HttpContext context)
                throws IOException {
            String host = target.startsWith("[") ? target.substring(1, target.length() - 1) : target;
            SSLSocket ssl = (SSLSocket) factory.createSocket(socket, host, port, true);
            SSLParameters params = ssl.getSSLParameters();
            params.setEndpointIdentificationAlgorithm("HTTPS");
            if (host.indexOf(':') < 0 && !host.matches("\\d{1,3}(\\.\\d{1,3}){3}")) {
                params.setServerNames(List.of(new SNIHostName(host)));
            }
            ssl.setSSLParameters(params);
            ssl.startHandshake();
            return ssl;
        }
    }
}
