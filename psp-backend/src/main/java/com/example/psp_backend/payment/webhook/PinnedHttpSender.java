package com.example.psp_backend.payment.webhook;

import com.example.psp_backend.payment.webhook.WebhookTargetGuard.RejectedTargetException;

import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Minimalan HTTP/1.1 POST za webhook, preko socket-a otvorenog ka adresi koju je vratio
 * {@link WebhookTargetGuard} (pinovan IP): ime hosta se razrešava tačno jednom, pri proveri.
 * Za https se TLS radi nad tom konekcijom sa SNI i proverom sertifikata za ime iz URL-a.
 * <p>
 * Ukupan rok ({@code timeout}) pokriva konekciju, TLS, slanje i čekanje statusne linije; po
 * isteku se socket zatvara (štiti i od servera koji odgovara bajt po bajt). Čita se samo
 * statusna linija; preusmerenja se ne prate.
 */
public class PinnedHttpSender {

    /** ishod slanja; {@code status} je -1 kad odgovor nije stigao */
    public record Response(int status, String error) {
        public boolean is2xx() {
            return status >= 200 && status < 300;
        }
    }

    private static final int MAX_STATUS_LINE = 8 * 1024;

    private final WebhookTargetGuard guard;
    private final ScheduledExecutorService watchdog;
    private final SSLSocketFactory tls;

    public PinnedHttpSender(WebhookTargetGuard guard, ScheduledExecutorService watchdog, SSLSocketFactory tls) {
        this.guard = guard;
        this.watchdog = watchdog;
        this.tls = tls;
    }

    public Response post(URI uri, Map<String, String> headers, byte[] body, Duration timeout) {
        InetAddress address;
        try {
            address = guard.resolve(uri);
        } catch (RejectedTargetException e) {
            return new Response(-1, e.getMessage());
        }
        boolean https = "https".equals(uri.getScheme().toLowerCase(Locale.ROOT));
        int port = uri.getPort() != -1 ? uri.getPort() : (https ? 443 : 80);
        String host = uri.getHost();
        String bareHost = host.startsWith("[") ? host.substring(1, host.length() - 1) : host;
        long deadline = System.nanoTime() + timeout.toNanos();

        Socket raw = new Socket();
        ScheduledFuture<?> kill = watchdog.schedule(() -> closeQuietly(raw), timeout.toMillis(), TimeUnit.MILLISECONDS);
        Socket socket = raw;
        try {
            raw.connect(new InetSocketAddress(address, port), (int) Math.max(1, timeout.toMillis()));
            if (https) {
                SSLSocket ssl = (SSLSocket) tls.createSocket(raw, bareHost, port, true);
                SSLParameters params = ssl.getSSLParameters();
                params.setEndpointIdentificationAlgorithm("HTTPS");
                if (!isIpLiteral(bareHost)) {
                    params.setServerNames(List.of(new SNIHostName(bareHost)));
                }
                ssl.setSSLParameters(params);
                socket = ssl;
                setReadTimeout(socket, deadline);
                ssl.startHandshake();
            }
            OutputStream out = socket.getOutputStream();
            out.write(requestHead(uri, host, port, https, headers, body.length));
            out.write(body);
            out.flush();
            setReadTimeout(socket, deadline);
            return new Response(readStatus(socket.getInputStream()), null);
        } catch (IOException e) {
            boolean timedOut = System.nanoTime() >= deadline || e instanceof SocketTimeoutException;
            return new Response(-1, timedOut ? "timeout" : "greška u konekciji");
        } catch (RuntimeException e) {
            return new Response(-1, "neispravan odgovor");
        } finally {
            kill.cancel(false);
            closeQuietly(socket);
            closeQuietly(raw);
        }
    }

    private static byte[] requestHead(URI uri, String host, int port, boolean https, Map<String, String> headers,
                                      int length) {
        String path = uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath();
        if (uri.getRawQuery() != null) {
            path += "?" + uri.getRawQuery();
        }
        boolean defaultPort = port == (https ? 443 : 80);
        StringBuilder head = new StringBuilder()
                .append("POST ").append(path).append(" HTTP/1.1\r\n")
                .append("Host: ").append(host).append(defaultPort ? "" : ":" + port).append("\r\n")
                .append("Content-Type: application/json\r\n")
                .append("Content-Length: ").append(length).append("\r\n")
                .append("User-Agent: psp-webhook/1.0\r\n")
                .append("Connection: close\r\n");
        headers.forEach((name, value) -> {
            if (name.indexOf('\r') >= 0 || name.indexOf('\n') >= 0 || value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0) {
                throw new IllegalArgumentException("Neispravno zaglavlje");
            }
            head.append(name).append(": ").append(value).append("\r\n");
        });
        return head.append("\r\n").toString().getBytes(StandardCharsets.US_ASCII);
    }

    /** "HTTP/1.1 200 OK" → 200 */
    private static int readStatus(InputStream in) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) != -1 && c != '\n') {
            if (line.size() >= MAX_STATUS_LINE) {
                throw new IOException("statusna linija predugačka");
            }
            line.write(c);
        }
        String[] parts = line.toString(StandardCharsets.US_ASCII).trim().split(" ", 3);
        if (parts.length < 2 || !parts[0].startsWith("HTTP/1.") || parts[1].length() != 3) {
            throw new IOException("neispravna statusna linija");
        }
        return Integer.parseInt(parts[1]);
    }

    private static void setReadTimeout(Socket socket, long deadline) throws IOException {
        long remainingMs = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
        if (remainingMs <= 0) {
            throw new SocketTimeoutException("rok istekao");
        }
        socket.setSoTimeout((int) remainingMs);
    }

    private static boolean isIpLiteral(String host) {
        return host.indexOf(':') >= 0 || host.matches("\\d{1,3}(\\.\\d{1,3}){3}");
    }

    private static void closeQuietly(Socket socket) {
        try {
            socket.close();
        } catch (IOException ignored) {
            // zatvaranje posle greške ili isteka roka
        }
    }
}
