package com.example.psp_backend.payment.webhook;

import com.example.psp_backend.common.exception.BusinessException;
import com.example.psp_backend.model.Client;
import com.example.psp_backend.model.UserAccount;
import com.example.psp_backend.repository.UserAccountRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.net.URISyntaxException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.Locale;

/**
 * Webhook podešavanja prodavca, iz PSP dashboard-a (ulogovan CLIENT korisnik): URL i rotacija
 * tajne za potpis. Tajna se vraća samo jednom, pri rotaciji, a čuva se šifrovana.
 * Promene se loguju bez URL-a i tajne (audit, PCI DSS 10).
 */
@Service
public class WebhookSettingsService {

    private static final Logger log = LoggerFactory.getLogger(WebhookSettingsService.class);
    static final String SECRET_PREFIX = "whsec_";
    private static final int SECRET_BYTES = 32;

    private final ClientWebhookRepository webhooks;
    private final UserAccountRepository users;
    private final WebhookSecretCipher cipher;
    private final Clock clock;
    private final WebhookTargetGuard guard;
    private final SecureRandom random = new SecureRandom();

    public WebhookSettingsService(ClientWebhookRepository webhooks, UserAccountRepository users,
                                  WebhookSecretCipher cipher, Clock clock, WebhookTargetGuard guard) {
        this.webhooks = webhooks;
        this.users = users;
        this.cipher = cipher;
        this.clock = clock;
        this.guard = guard;
    }

    public record WebhookView(String url, boolean secretConfigured, Instant secretRotatedAt) {
    }

    @Transactional(readOnly = true)
    public WebhookView get(String username) {
        Client client = resolveClient(username);
        return webhooks.findByClientId(client.getId())
                .map(WebhookSettingsService::view)
                .orElse(new WebhookView(null, false, null));
    }

    @Transactional
    public WebhookView setUrl(String username, String url) {
        Client client = resolveClient(username);
        String normalized = validateUrl(url);
        ClientWebhook webhook = findOrCreate(client);
        webhook.setUrl(normalized);
        webhooks.save(webhook);
        log.info("Webhook URL promenjen (merchantId={}, korisnik={})", client.getMerchantId(), username);
        return view(webhook);
    }

    /** nova tajna (stara odmah prestaje da važi); vraća se samo ovde, u čitljivom obliku */
    @Transactional
    public String rotateSecret(String username) {
        Client client = resolveClient(username);
        if (!cipher.isConfigured()) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Webhook tajne trenutno ne mogu da se prave (ključ nije podešen na PSP-u)");
        }
        byte[] raw = new byte[SECRET_BYTES];
        random.nextBytes(raw);
        String secret = SECRET_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(raw);

        ClientWebhook webhook = findOrCreate(client);
        if (webhook.getId() == null) {
            webhook = webhooks.saveAndFlush(webhook);
        }
        webhook.setSecretEnc(cipher.encrypt(secret, client.getId()));
        webhook.setRotatedAt(Instant.now(clock));
        webhooks.save(webhook);
        log.info("Webhook tajna rotirana (merchantId={}, korisnik={})", client.getMerchantId(), username);
        return secret;
    }

    private ClientWebhook findOrCreate(Client client) {
        return webhooks.findByClientId(client.getId()).orElseGet(() -> ClientWebhook.builder()
                .client(client)
                .createdAt(Instant.now(clock))
                .build());
    }

    private static WebhookView view(ClientWebhook w) {
        return new WebhookView(w.getUrl(), w.getSecretEnc() != null, w.getRotatedAt());
    }

    /**
     * Apsolutni http(s) URL sa hostom, bez korisničkog imena/lozinke i fragmenta, do 500 znakova,
     * čiji host vodi samo na javne adrese (SSRF, WebhookTargetGuard). localhost i privatne adrese
     * su dozvoljeni samo sa psp.webhook.allow-private-hosts=true (dev profil).
     */
    String validateUrl(String url) {
        String value = url == null ? "" : url.trim();
        URI uri;
        try {
            uri = new URI(value);
        } catch (URISyntaxException e) {
            throw invalidUrl();
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (value.length() > 500 || !uri.isAbsolute() || !(scheme.equals("http") || scheme.equals("https"))
                || uri.getHost() == null || uri.getRawUserInfo() != null || uri.getRawFragment() != null) {
            throw invalidUrl();
        }
        try {
            guard.resolve(uri);
        } catch (WebhookTargetGuard.RejectedTargetException e) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "Webhook URL nije dozvoljen: " + e.getMessage());
        }
        return value;
    }

    private static BusinessException invalidUrl() {
        return new BusinessException(HttpStatus.BAD_REQUEST,
                "Webhook URL mora biti apsolutna http(s) adresa, bez korisničkih podataka i fragmenta, do 500 znakova");
    }

    private Client resolveClient(String username) {
        UserAccount user = users.findByUsername(username);
        if (user == null || user.getClient() == null) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "Nalog nije povezan sa klijentom");
        }
        return user.getClient();
    }
}
