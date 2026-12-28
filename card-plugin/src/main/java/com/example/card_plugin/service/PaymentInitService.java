package com.example.card_plugin.service;

import com.example.card_plugin.dto.InitPaymentRequest;
import com.example.card_plugin.dto.InitPaymentResponse;
import com.example.card_plugin.dto.bank.BankCreatePaymentRequest;
import com.example.card_plugin.dto.bank.BankCreatePaymentResponse;
import com.example.card_plugin.exception.CardPluginException;
import com.example.card_plugin.model.CardPayment;
import com.example.card_plugin.repository.CardPaymentRepository;
import com.example.card_plugin.service.bank.BankClient;
import com.example.card_plugin.service.bank.BankRejectedException;
import com.example.card_plugin.service.bank.BankUnavailableException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;

/**
 * (a) Init plaćanja: upisuje red sa novim STAN-om i pspTimestamp-om, pa traži formu od banke.
 * <p>
 * Namerno nije transakcioni: red se commituje pre poziva banke, da bi ponovljen init (posle
 * timeout-a ili 502) poslao banci <b>isti</b> STAN i pspTimestamp, pa banka vrati istu formu
 * umesto da napravi drugu. Poziv banke ne drži otvorenu transakciju ni konekciju ka bazi.
 */
@Slf4j
@Service
public class PaymentInitService {

    private final CardPaymentRepository repository;
    private final StanGenerator stanGenerator;
    private final BankClient bankClient;
    private final Clock clock;

    public PaymentInitService(CardPaymentRepository repository, StanGenerator stanGenerator,
                              BankClient bankClient, Clock clock) {
        this.repository = repository;
        this.stanGenerator = stanGenerator;
        this.bankClient = bankClient;
        this.clock = clock;
    }

    /** @param created true ako je ovaj poziv napravio red (201), false za ponovljen init (200) */
    public record InitResult(InitPaymentResponse response, boolean created) {
    }

    public InitResult init(InitPaymentRequest request) {
        boolean created = false;
        CardPayment payment = repository.findByPspTransactionId(request.pspTransactionId()).orElse(null);
        if (payment == null) {
            try {
                payment = repository.saveAndFlush(newPayment(request));
                created = true;
            } catch (DataIntegrityViolationException e) {
                // istovremeni init sa istim pspTransactionId je bio brži
                payment = repository.findByPspTransactionId(request.pspTransactionId()).orElseThrow(() -> e);
            }
        }
        if (!created) {
            requireSameRequest(payment, request);
        }
        if (payment.getStatus().isClosedForInit()) {
            throw new CardPluginException(HttpStatus.CONFLICT,
                    "Plaćanje je već završeno sa statusom " + payment.getStatus());
        }
        if (payment.getPaymentId() != null) {
            return new InitResult(InitPaymentResponse.from(payment), created);
        }

        BankCreatePaymentResponse form = requestForm(payment);
        repository.markPending(payment.getId(), form.paymentId(), form.paymentUrl(), form.expiresAt(),
                clock.instant());
        CardPayment stored = repository.findById(payment.getId()).orElseThrow();
        if (!form.paymentId().equals(stored.getPaymentId())) {
            // banka je idempotentna po merchantId + STAN + pspTimestamp, pa ovo ne bi smelo da se desi
            log.error("Init {}: banka je vratila PAYMENT_ID {}, a upisan je {}",
                    stored.getPspTransactionId(), form.paymentId(), stored.getPaymentId());
            throw new CardPluginException(HttpStatus.BAD_GATEWAY, "Neočekivan odgovor banke");
        }
        log.info("Init {}: forma {} (merchant {}, STAN {}, {} {}), važi do {}", stored.getPspTransactionId(),
                stored.getPaymentId(), stored.getAcquirerMerchantId(), stored.getStan(),
                stored.getAmount().setScale(2, RoundingMode.UNNECESSARY), stored.getCurrency(),
                stored.getExpiresAt());
        return new InitResult(InitPaymentResponse.from(stored), created);
    }

    private CardPayment newPayment(InitPaymentRequest request) {
        Instant now = clock.instant();
        return CardPayment.builder()
                .pspTransactionId(request.pspTransactionId())
                .pspMerchantId(request.pspMerchantId())
                .acquirerMerchantId(request.config().acquirerMerchantId())
                .amount(request.amount())
                .currency(request.currency())
                .stan(stanGenerator.next())
                .pspTimestamp(now)
                .createdAt(now)
                .updatedAt(now)
                .build();
    }

    private static void requireSameRequest(CardPayment payment, InitPaymentRequest request) {
        boolean same = payment.getAmount().compareTo(request.amount()) == 0
                && payment.getCurrency().equals(request.currency())
                && payment.getAcquirerMerchantId().equals(request.config().acquirerMerchantId())
                && payment.getPspMerchantId().equals(request.pspMerchantId());
        if (!same) {
            throw new CardPluginException(HttpStatus.CONFLICT,
                    "Isti pspTransactionId je već poslat sa drugačijim iznosom, valutom ili prodavcem");
        }
    }

    private BankCreatePaymentResponse requestForm(CardPayment payment) {
        BankCreatePaymentRequest bankRequest = new BankCreatePaymentRequest(
                payment.getAcquirerMerchantId(),
                payment.getAmount().setScale(2, RoundingMode.UNNECESSARY),
                payment.getCurrency(),
                payment.getStan(),
                payment.getPspTimestamp());
        try {
            return bankClient.createPaymentRequest(bankRequest);
        } catch (BankUnavailableException e) {
            log.warn("Init {}: banka nije odgovorila ({}{}); Core može da ponovi init",
                    payment.getPspTransactionId(), e.getMessage(),
                    e.getCause() == null ? "" : ": " + e.getCause());
            throw new CardPluginException(HttpStatus.BAD_GATEWAY, "Banka trenutno nije dostupna");
        } catch (BankRejectedException e) {
            repository.markInitRejected(payment.getId(), clock.instant());
            log.warn("Init {}: banka je odbila zahtev (HTTP {}, merchant {})",
                    payment.getPspTransactionId(), e.getBankStatus(), payment.getAcquirerMerchantId());
            throw mapRejection(e);
        }
    }

    private static CardPluginException mapRejection(BankRejectedException e) {
        return switch (e.getBankStatus()) {
            case 404 -> new CardPluginException(HttpStatus.UNPROCESSABLE_CONTENT,
                    "Banka ne poznaje prodavca (config.acquirerMerchantId)");
            case 400 -> new CardPluginException(HttpStatus.BAD_REQUEST,
                    e.getBankMessage() != null ? "Banka je odbila zahtev: " + e.getBankMessage()
                            : "Banka je odbila zahtev");
            default -> new CardPluginException(HttpStatus.BAD_GATEWAY, "Neočekivan odgovor banke");
        };
    }
}
