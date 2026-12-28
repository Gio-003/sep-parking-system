package com.example.acquirer_bank.service;

import com.example.acquirer_bank.config.PaymentProperties;
import com.example.acquirer_bank.common.ips.IpsQr;
import com.example.acquirer_bank.config.PspProperties;
import com.example.acquirer_bank.config.QrProperties;
import com.example.acquirer_bank.dto.*;
import com.example.acquirer_bank.exception.BankException;
import com.example.acquirer_bank.exception.PaymentGoneException;
import com.example.acquirer_bank.model.Account;
import com.example.acquirer_bank.model.BankTransaction;
import com.example.acquirer_bank.model.PaymentMethod;
import com.example.acquirer_bank.model.PaymentRequest;
import com.example.acquirer_bank.model.PaymentRequestStatus;
import com.example.acquirer_bank.repository.AccountRepository;
import com.example.acquirer_bank.repository.BankTransactionRepository;
import com.example.acquirer_bank.repository.PaymentRequestRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

/**
 * PaymentRequest od nastanka do statusa: kreiranje forme (PAYMENT_ID / PAYMENT_URL),
 * podaci za prikaz forme, upit PSP-a za status i istek.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentRequestService {

    /** nasumičan deo poziva na broj u QR kodu */
    private static final SecureRandom REFERENCES = new SecureRandom();

    static final String MSG_EXPIRED = "Rok za plaćanje je istekao";
    static final String MSG_USED = "Plaćanje je već pokušano";

    private final PaymentRequestRepository paymentRequestRepository;
    private final BankTransactionRepository bankTransactionRepository;
    private final AccountRepository accountRepository;
    private final ExchangeRateProvider exchangeRateProvider;
    private final PspCallbackClient callbackClient;
    private final PaymentProperties paymentProperties;
    private final PspProperties pspProperties;
    private final QrProperties qrProperties;
    private final Clock clock;

    /** Rezultat kreiranja; {@code created} je false kada je vraćen postojeći (idempotentan) zahtev. */
    public record CreateResult(CreatePaymentResponse response, boolean created) {}

    /**
     * Kreira formu za plaćanje. Isti MERCHANT_ID + STAN + PSP_TIMESTAMP sa istim iznosom i
     * valutom vraća postojeću formu (ponovljen zahtev PSP-a), a sa drugačijim daje 409.
     */
    public CreateResult create(CreatePaymentRequest request) {
        return create(request, PaymentMethod.CARD);
    }

    /**
     * Isto kao {@link #create(CreatePaymentRequest)}, za dati način plaćanja. Za QR se pri
     * kreiranju utvrđuju iznos u RSD (kurs banke) i poziv na broj iz QR koda.
     */
    public CreateResult create(CreatePaymentRequest request, PaymentMethod method) {
        // Postgres čuva mikrosekunde; bez skraćivanja kasniji upit po pspTimestamp ne bi našao red
        Instant pspTimestamp = request.pspTimestamp().truncatedTo(ChronoUnit.MICROS);

        accountRepository.findByMerchantId(request.merchantId())
                .filter(Account::isMerchant)
                .orElseThrow(() -> new BankException(HttpStatus.NOT_FOUND, "Nepoznat MERCHANT_ID"));
        // nepodržana valuta se odbija odmah, a ne tek kad kupac pošalje karticu
        BigDecimal rate = exchangeRateProvider.rateFor(request.currency());

        Optional<PaymentRequest> existing = paymentRequestRepository.findByMerchantIdAndStanAndPspTimestamp(
                request.merchantId(), request.stan(), pspTimestamp);
        if (existing.isPresent()) {
            return new CreateResult(toCreateResponse(requireSameRequest(existing.get(), request, method)), false);
        }

        Instant now = clock.instant();
        PaymentRequest paymentRequest = PaymentRequest.builder()
                .merchantId(request.merchantId())
                .stan(request.stan())
                .pspTimestamp(pspTimestamp)
                .amount(request.amount())
                .currency(request.currency())
                .createdAt(now)
                .expiresAt(now.plus(paymentProperties.ttl()))
                .method(method)
                .build();
        if (method == PaymentMethod.QR) {
            paymentRequest.setExchangeRate(rate);
            paymentRequest.setAmountRsd(ExchangeRateProvider.convert(request.amount(), rate));
            paymentRequest.setQrReference(IpsQr.model97(String.format("%012d",
                    REFERENCES.nextLong(1_000_000_000_000L))));
        }
        try {
            paymentRequest = paymentRequestRepository.saveAndFlush(paymentRequest);
        } catch (DataIntegrityViolationException e) {
            // isti zahtev je paralelno upisan; jedinstveni ključ je presudio, vraćamo upisani
            PaymentRequest winner = paymentRequestRepository.findByMerchantIdAndStanAndPspTimestamp(
                    request.merchantId(), request.stan(), pspTimestamp).orElseThrow(() -> e);
            return new CreateResult(toCreateResponse(requireSameRequest(winner, request, method)), false);
        }
        log.info("Kreiran PaymentRequest {} ({}, merchant {}, STAN {}, {} {})", paymentRequest.getPaymentId(),
                method, paymentRequest.getMerchantId(), paymentRequest.getStan(),
                paymentRequest.getAmount(), paymentRequest.getCurrency());
        return new CreateResult(toCreateResponse(paymentRequest), true);
    }

    /** Podaci za prikaz forme; 410 ako je forma istekla ili iskorišćena. */
    public PaymentFormResponse getForm(UUID paymentId) {
        PaymentRequest pr = findCardRequest(paymentId);
        if (pr.getStatus() != PaymentRequestStatus.CREATED || isPastExpiry(pr, clock.instant())) {
            throw goneException(pr);
        }
        Account merchant = accountRepository.findByMerchantId(pr.getMerchantId())
                .orElseThrow(() -> new IllegalStateException("Račun prodavca ne postoji za " + pr.getMerchantId()));
        return new PaymentFormResponse(pr.getPaymentId(), pr.getAmount(), pr.getCurrency(),
                merchant.getOwnerName(), pr.getExpiresAt());
    }

    /** Upit PSP-a za status kada callback nije stigao. */
    public TransactionStatusResponse getStatus(String merchantId, String stan, Instant pspTimestamp) {
        PaymentRequest pr = paymentRequestRepository.findByMerchantIdAndStanAndPspTimestamp(
                        merchantId, stan, pspTimestamp.truncatedTo(ChronoUnit.MICROS))
                .orElseThrow(() -> new BankException(HttpStatus.NOT_FOUND, "Transakcija nije pronađena"));
        Optional<BankTransaction> tx = bankTransactionRepository.findByPaymentRequestId(pr.getId());
        return new TransactionStatusResponse(pr.getPaymentId(), pr.getMerchantId(), pr.getStan(),
                pr.getPspTimestamp(), pr.getAmount(), pr.getCurrency(), resolveStatus(pr, tx),
                tx.map(BankTransaction::getGlobalTransactionId).orElse(null),
                tx.map(BankTransaction::getAcquirerTimestamp).orElse(null));
    }

    PaymentRequest findByPaymentId(UUID paymentId) {
        return paymentRequestRepository.findByPaymentId(paymentId)
                .orElseThrow(() -> new BankException(HttpStatus.NOT_FOUND, "Plaćanje nije pronađeno"));
    }

    /** Zahtev za plaćanje karticom; QR zahtev se ne može platiti formom (404, kao da ne postoji). */
    PaymentRequest findCardRequest(UUID paymentId) {
        PaymentRequest pr = findByPaymentId(paymentId);
        if (pr.isQr()) {
            throw new BankException(HttpStatus.NOT_FOUND, "Plaćanje nije pronađeno");
        }
        return pr;
    }

    /** Zahtev za plaćanje IPS QR kodom; zahtev za karticu nije dostupan kao QR (404). */
    PaymentRequest findQrRequest(UUID paymentId) {
        PaymentRequest pr = findByPaymentId(paymentId);
        if (!pr.isQr()) {
            throw new BankException(HttpStatus.NOT_FOUND, "Plaćanje nije pronađeno");
        }
        return pr;
    }

    /**
     * Izuzetak za formu koja se više ne može koristiti. Ako joj je upravo prošao rok,
     * označava je kao EXPIRED i (samo jednom) javlja PSP-u.
     */
    PaymentGoneException goneException(PaymentRequest pr) {
        if (pr.getStatus() == PaymentRequestStatus.USED) {
            PaymentStatus status = resolveStatus(pr, bankTransactionRepository.findByPaymentRequestId(pr.getId()));
            return new PaymentGoneException(MSG_USED, redirectUrl(pr.getPaymentId(), status));
        }
        expireIfDue(pr);
        return new PaymentGoneException(MSG_EXPIRED, redirectUrl(pr.getPaymentId(), PaymentStatus.EXPIRED));
    }

    void expireIfDue(PaymentRequest pr) {
        Instant now = clock.instant();
        if (pr.getStatus() == PaymentRequestStatus.CREATED
                && paymentRequestRepository.markExpired(pr.getPaymentId(), now)) {
            log.info("PaymentRequest {} je istekao bez pokušaja plaćanja", pr.getPaymentId());
            if (pr.isQr()) {
                return; // qr-plugin ishod saznaje upitom statusa; callback ide samo card-plugin-u
            }
            callbackClient.send(new BankCallback(pr.getMerchantId(), pr.getStan(), pr.getPspTimestamp(),
                    pr.getPaymentId(), PaymentStatus.EXPIRED, null, now));
        }
    }

    /**
     * Status za PSP. Ishod iz BankTransaction-a ima prednost; bez njega:
     * neiskorišćena forma je PENDING dok ne istekne (pa EXPIRED), a iskorišćen pokušaj je
     * PENDING samo tokom {@code processingTimeout}, posle čega se smatra greškom (ERROR).
     */
    PaymentStatus resolveStatus(PaymentRequest pr, Optional<BankTransaction> tx) {
        if (tx.isPresent()) {
            return switch (tx.get().getStatus()) {
                case RESERVED -> PaymentStatus.RESERVED;
                case DECLINED -> PaymentStatus.DECLINED;
                case ERROR -> PaymentStatus.ERROR;
                case REFUNDED -> PaymentStatus.REFUNDED;
            };
        }
        Instant now = clock.instant();
        return switch (pr.getStatus()) {
            case EXPIRED -> PaymentStatus.EXPIRED;
            case CREATED -> isPastExpiry(pr, now) ? PaymentStatus.EXPIRED : PaymentStatus.PENDING;
            case USED -> pr.getUsedAt() == null
                    || !now.isBefore(pr.getUsedAt().plus(paymentProperties.processingTimeout()))
                    ? PaymentStatus.ERROR : PaymentStatus.PENDING;
        };
    }

    /** URL za povratak kupca na PSP. Status je samo za prikaz; PSP mu ne veruje. */
    String redirectUrl(UUID paymentId, PaymentStatus status) {
        return redirectUrl(pspProperties.returnUrl(), paymentId, status);
    }

    /** Povratak kupca sa stranice sa QR kodom na qr-plugin. Status je samo za prikaz. */
    String qrRedirectUrl(UUID paymentId, PaymentStatus status) {
        return redirectUrl(qrProperties.returnUrl(), paymentId, status);
    }

    private static String redirectUrl(String returnUrl, UUID paymentId, PaymentStatus status) {
        return UriComponentsBuilder.fromUriString(returnUrl)
                .queryParam("paymentId", paymentId)
                .queryParam("status", status)
                .build().toUriString();
    }

    static boolean isPastExpiry(PaymentRequest pr, Instant now) {
        return !now.isBefore(pr.getExpiresAt());
    }

    private static PaymentRequest requireSameRequest(PaymentRequest existing, CreatePaymentRequest request,
                                                     PaymentMethod method) {
        if (existing.getAmount().compareTo(request.amount()) != 0
                || !existing.getCurrency().equals(request.currency())
                || existing.isQr() != (method == PaymentMethod.QR)) {
            throw new BankException(HttpStatus.CONFLICT,
                    "Zahtev sa istim MERCHANT_ID, STAN i PSP_TIMESTAMP već postoji sa drugim iznosom, valutom "
                            + "ili načinom plaćanja");
        }
        return existing;
    }

    private CreatePaymentResponse toCreateResponse(PaymentRequest pr) {
        String base = pr.isQr() ? qrProperties.pageBaseUrl() : paymentProperties.formBaseUrl();
        return new CreatePaymentResponse(pr.getPaymentId(), base + pr.getPaymentId(), pr.getExpiresAt());
    }
}
