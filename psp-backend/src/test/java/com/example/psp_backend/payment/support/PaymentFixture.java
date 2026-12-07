package com.example.psp_backend.payment.support;

import com.example.psp_backend.model.Client;
import com.example.psp_backend.model.ClientPaymentMethod;
import com.example.psp_backend.payment.transaction.PspTransaction;
import com.example.psp_backend.payment.transaction.PspTransactionRepository;
import com.example.psp_backend.payment.transaction.TransactionEventRepository;
import com.example.psp_backend.payment.transaction.TransactionService;
import com.example.psp_backend.payment.transaction.TransactionService.InitCommand;
import com.example.psp_backend.payment.webhook.ClientWebhookRepository;
import com.example.psp_backend.payment.webhook.WebhookDeliveryRepository;
import com.example.psp_backend.repository.ClientPaymentMethodRepository;
import com.example.psp_backend.repository.ClientRepository;
import com.example.psp_backend.repository.PaymentMethodRepository;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static com.example.psp_backend.payment.support.TestClients.client;
import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.example.psp_backend.payment.support.PluginWireMock.SERVER;

/** Prodavac sa CARD-om i transakcija za checkout testove. */
@Component
public class PaymentFixture {

    public static final String ACQUIRER_MERCHANT_ID = "BANK-MRC-PARKING-01";
    public static final String PAYMENT_ID = "0b6f6a7e-2f0c-4f43-9d8c-3c1e2b9a7d10";
    public static final String FORM_URL = "https://localhost:4201/pay/" + PAYMENT_ID;

    private final ClientRepository clients;
    private final PaymentMethodRepository methods;
    private final ClientPaymentMethodRepository clientMethods;
    private final TransactionService service;
    private final PspTransactionRepository transactions;
    private final TransactionEventRepository events;
    private final WebhookDeliveryRepository deliveries;
    private final ClientWebhookRepository webhooks;

    public PaymentFixture(ClientRepository clients, PaymentMethodRepository methods, ClientPaymentMethodRepository clientMethods,
                    TransactionService service, PspTransactionRepository transactions, TransactionEventRepository events,
                          WebhookDeliveryRepository deliveries, ClientWebhookRepository webhooks) {
        this.clients = clients;
        this.methods = methods;
        this.clientMethods = clientMethods;
        this.service = service;
        this.transactions = transactions;
        this.events = events;
        this.deliveries = deliveries;
        this.webhooks = webhooks;
    }

    public Client merchant(String merchantId, boolean cardActive, String cardConfigJson) {
        Client c = clients.save(client(merchantId));
        clientMethods.save(ClientPaymentMethod.builder()
                .client(c).paymentMethod(methods.findByCode("CARD").orElseThrow())
                .active(cardActive).configJson(cardConfigJson).build());
        return c;
    }

    public Client parking() {
        return merchant("MRC-parking", true, "{\"acquirerMerchantId\":\"" + ACQUIRER_MERCHANT_ID + "\"}");
    }

    public PspTransaction transaction(Client c, String orderId) {
        return service.init(c.getId(), new InitCommand(orderId, new BigDecimal("250.00"), "RSD", Instant.now()))
                .transaction();
    }

    public void expire(PspTransaction t) {
        PspTransaction fresh = transactions.findById(t.getId()).orElseThrow();
        fresh.setExpiresAt(Instant.now().minusSeconds(1));
        transactions.save(fresh);
    }

    public PspTransaction reload(PspTransaction t) {
        return transactions.findById(t.getId()).orElseThrow();
    }

    public static String pluginBody(UUID id) {
        return """
                {"pspTransactionId":"%s","paymentUrl":"%s","paymentId":"%s","stan":"000042",
                 "pspTimestamp":"2026-12-06T10:00:00.123456Z","expiresAt":"2026-12-06T10:15:00Z"}"""
                .formatted(id, FORM_URL, PAYMENT_ID);
    }

    public static void stubPluginOk(UUID id) {
        SERVER.stubFor(post(urlEqualTo("/card/api/payments")).willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody(pluginBody(id))));
    }

    public void cleanUp() {
        deliveries.deleteAll();
        webhooks.deleteAll();
        events.deleteAll();
        transactions.deleteAll();
        clientMethods.deleteAll();
        clients.deleteAll(clients.findAll().stream().filter(c -> c.getMerchantId().startsWith("MRC-")).toList());
    }

    /** transakcija koju je kupac poslao na formu banke (CARD), bez poziva plugina */
    public PspTransaction redirected(Client c, String orderId) {
        PspTransaction t = transactions.findById(transaction(c, orderId).getId()).orElseThrow();
        t.setPaymentMethod("CARD");
        t.setStatus(com.example.psp_backend.payment.transaction.TransactionStatus.REDIRECTED);
        t.setPaymentId(PAYMENT_ID);
        t.setPaymentUrl(FORM_URL);
        t.setStan("000042");
        t.setPspTimestamp(Instant.parse("2026-12-06T10:00:00.123456Z"));
        return transactions.save(t);
    }

    public PspTransaction save(PspTransaction t) {
        return transactions.save(t);
    }
}
