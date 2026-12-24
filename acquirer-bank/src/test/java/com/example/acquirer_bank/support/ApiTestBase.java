package com.example.acquirer_bank.support;

import com.example.acquirer_bank.common.crypto.CvvCalculator;
import com.example.acquirer_bank.repository.AccountRepository;
import com.example.acquirer_bank.repository.BankTransactionRepository;
import com.example.acquirer_bank.repository.PaymentRequestRepository;
import com.example.acquirer_bank.service.ExchangeRateProvider;
import com.example.acquirer_bank.service.PspCallbackClient;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Zajednička osnova za API testove nad H2. Sve klase koje je nasleđuju dele isti Spring
 * kontekst (iste mock/spy zamene), pa se kontekst pravi samo jednom.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestClockConfig.class)
public abstract class ApiTestBase {

    protected static final String MERCHANT_ID = "BANK-MRC-PARKING-01";
    private static final AtomicLong NEXT_STAN = new AtomicLong(100_000);

    @Autowired protected MockMvc mockMvc;
    @Autowired protected MutableClock clock;
    @Autowired protected CvvCalculator cvvCalculator;
    @Autowired protected AccountRepository accountRepository;
    @Autowired protected PaymentRequestRepository paymentRequestRepository;
    @Autowired protected BankTransactionRepository bankTransactionRepository;

    /** Callback se ne šalje stvarno; testovi proveravaju šta bi bilo poslato. */
    @MockitoBean protected PspCallbackClient callbackClient;
    /** Spy da bi test mogao da izazove tehničku grešku pri obradi. */
    @MockitoSpyBean protected ExchangeRateProvider exchangeRateProvider;

    @BeforeEach
    void resetClock() {
        clock.reset();
    }

    protected static String nextStan() {
        return String.valueOf(NEXT_STAN.incrementAndGet());
    }

    protected static String createJson(String merchantId, String amount, String currency, String stan,
                                       Instant pspTimestamp) {
        return """
                {"merchantId":"%s","amount":%s,"currency":"%s","stan":"%s","pspTimestamp":"%s"}
                """.formatted(merchantId, amount, currency, stan, pspTimestamp);
    }

    protected ResultActions postCreate(String json) throws Exception {
        return mockMvc.perform(post("/bank/api/payment-requests")
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    /** Kreira formu i vraća PAYMENT_ID. */
    protected UUID createPayment(String amount, String currency) throws Exception {
        String body = postCreate(createJson(MERCHANT_ID, amount, currency, nextStan(), clock.instant()))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(body, "$.paymentId"));
    }

    protected ResultActions getForm(UUID paymentId) throws Exception {
        return mockMvc.perform(get("/bank/pay/{id}", paymentId));
    }

    protected ResultActions pay(UUID paymentId, String pan, String cvv, String holder, String expiry)
            throws Exception {
        String json = """
                {"pan":"%s","securityCode":"%s","cardHolderName":"%s","expiry":"%s"}
                """.formatted(pan, cvv, holder, expiry);
        return mockMvc.perform(post("/bank/pay/{id}", paymentId)
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    /** Plaćanje ispravnim podacima seed kartice (pravi CVV se računa iz ključa). */
    protected ResultActions paySeedCard(UUID paymentId, String pan, int month, int year) throws Exception {
        return pay(paymentId, pan, cvvCalculator.compute(pan, month, year), "TEST KUPAC",
                String.format("%02d/%02d", month, year % 100));
    }

    /** CVV koji sigurno nije ispravan za datu karticu. */
    protected String wrongCvv(String pan, int month, int year) {
        String right = cvvCalculator.compute(pan, month, year);
        return String.format("%03d", (Integer.parseInt(right) + 1) % 1000);
    }
}
