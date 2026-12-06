package com.example.psp_backend.payment.checkout;

import com.example.psp_backend.model.Client;
import com.example.psp_backend.model.ClientPaymentMethod;
import com.example.psp_backend.payment.transaction.PspTransaction;
import com.example.psp_backend.payment.transaction.PspTransactionRepository;
import com.example.psp_backend.payment.transaction.TransactionEventRepository;
import com.example.psp_backend.payment.transaction.TransactionService;
import com.example.psp_backend.payment.transaction.TransactionService.InitCommand;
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
class CheckoutFixture {

    static final String ACQUIRER_MERCHANT_ID = "BANK-MRC-PARKING-01";
    static final String PAYMENT_ID = "0b6f6a7e-2f0c-4f43-9d8c-3c1e2b9a7d10";
    static final String FORM_URL = "https://localhost:4201/pay/" + PAYMENT_ID;

    private final ClientRepository clients;
    private final PaymentMethodRepository methods;
    private final ClientPaymentMethodRepository clientMethods;
    private final TransactionService service;
    private final PspTransactionRepository transactions;
    private final TransactionEventRepository events;

    CheckoutFixture(ClientRepository clients, PaymentMethodRepository methods, ClientPaymentMethodRepository clientMethods,
                    TransactionService service, PspTransactionRepository transactions, TransactionEventRepository events) {
        this.clients = clients;
        this.methods = methods;
        this.clientMethods = clientMethods;
        this.service = service;
        this.transactions = transactions;
        this.events = events;
    }

    Client merchant(String merchantId, boolean cardActive, String cardConfigJson) {
        Client c = clients.save(client(merchantId));
        clientMethods.save(ClientPaymentMethod.builder()
                .client(c).paymentMethod(methods.findByCode("CARD").orElseThrow())
                .active(cardActive).configJson(cardConfigJson).build());
        return c;
    }

    Client parking() {
        return merchant("MRC-parking", true, "{\"acquirerMerchantId\":\"" + ACQUIRER_MERCHANT_ID + "\"}");
    }

    PspTransaction transaction(Client c, String orderId) {
        return service.init(c.getId(), new InitCommand(orderId, new BigDecimal("250.00"), "RSD", Instant.now()))
                .transaction();
    }

    void expire(PspTransaction t) {
        PspTransaction fresh = transactions.findById(t.getId()).orElseThrow();
        fresh.setExpiresAt(Instant.now().minusSeconds(1));
        transactions.save(fresh);
    }

    PspTransaction reload(PspTransaction t) {
        return transactions.findById(t.getId()).orElseThrow();
    }

    static String pluginBody(UUID id) {
        return """
                {"pspTransactionId":"%s","paymentUrl":"%s","paymentId":"%s","stan":"000042",
                 "pspTimestamp":"2026-12-06T10:00:00.123456Z","expiresAt":"2026-12-06T10:15:00Z"}"""
                .formatted(id, FORM_URL, PAYMENT_ID);
    }

    static void stubPluginOk(UUID id) {
        SERVER.stubFor(post(urlEqualTo("/card/api/payments")).willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody(pluginBody(id))));
    }

    void cleanUp() {
        events.deleteAll();
        transactions.deleteAll();
        clientMethods.deleteAll();
        clients.deleteAll(clients.findAll().stream().filter(c -> c.getMerchantId().startsWith("MRC-")).toList());
    }
}
