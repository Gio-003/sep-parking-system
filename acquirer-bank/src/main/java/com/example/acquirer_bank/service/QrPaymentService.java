package com.example.acquirer_bank.service;

import com.example.acquirer_bank.common.ips.IpsQr;
import com.example.acquirer_bank.common.ips.IpsQrException;
import com.example.acquirer_bank.common.ips.QrCodeImages;
import com.example.acquirer_bank.config.QrProperties;
import com.example.acquirer_bank.dto.PaymentStatus;
import com.example.acquirer_bank.dto.QrPageResponse;
import com.example.acquirer_bank.dto.QrPayResponse;
import com.example.acquirer_bank.dto.QrPreviewResponse;
import com.example.acquirer_bank.exception.BankException;
import com.example.acquirer_bank.model.Account;
import com.example.acquirer_bank.model.BankTransaction;
import com.example.acquirer_bank.model.PaymentRequest;
import com.example.acquirer_bank.model.PaymentRequestStatus;
import com.example.acquirer_bank.repository.AccountRepository;
import com.example.acquirer_bank.repository.BankTransactionRepository;
import com.example.acquirer_bank.repository.PaymentRequestRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

/**
 * Plaćanje IPS QR kodom (spec, "Plaćanje QR kodom"): isti PaymentRequest kao za karticu
 * (MERCHANT_ID, STAN, PSP_TIMESTAMP, jedan pokušaj, rok), samo što kupac umesto forme vidi QR kod
 * i plaća ga skeniranjem u mobilnoj aplikaciji banke, sa računa sa kog je prijavljen.
 * <ol>
 *   <li>{@link #page}: stranica sa QR kodom; prati status i vraća kupca kad plaćanje ima ishod</li>
 *   <li>{@link #preview}: mobilna aplikacija šalje skenirani sadržaj; banka ga proverava po
 *       IPS pravilima i po zahtevu (račun primaoca, iznos u RSD, rok)</li>
 *   <li>{@link #pay}: jedan pokušaj, rezervacija sa računa klijenta</li>
 * </ol>
 * qr-plugin ishod saznaje upitom statusa ({@code GET /bank/api/transactions}), bez callback-a.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class QrPaymentService {

    static final String MSG_RESERVED = "Plaćanje je uspešno";
    static final String MSG_DECLINED = "Plaćanje je odbijeno: nema dovoljno sredstava na računu.";
    static final String MSG_ERROR = "Došlo je do greške pri obradi plaćanja.";

    private final PaymentRequestService requests;
    private final PaymentRequestRepository paymentRequestRepository;
    private final BankTransactionRepository bankTransactionRepository;
    private final AccountRepository accountRepository;
    private final QrPaymentProcessor processor;
    private final CardPaymentProcessor errors;
    private final QrProperties qrProperties;
    private final Clock clock;

    /** Stranica sa QR kodom: QR dok čeka uplatu, a posle ishoda adresa za povratak kupca. */
    public QrPageResponse page(UUID paymentId) {
        PaymentRequest pr = requests.findQrRequest(paymentId);
        requests.expireIfDue(pr);
        PaymentStatus status = requests.resolveStatus(pr,
                bankTransactionRepository.findByPaymentRequestId(pr.getId()));
        Account merchant = merchant(pr);
        boolean payable = status == PaymentStatus.PENDING && pr.getStatus() == PaymentRequestStatus.CREATED;
        String payload = ipsQr(pr, merchant).toPayload();
        return new QrPageResponse(pr.getPaymentId(), merchant.getOwnerName(), merchant.getAccountNumber(),
                pr.getAmount(), pr.getCurrency(), pr.getAmountRsd(), pr.getExchangeRate(),
                payable ? payload : null, payable ? QrCodeImages.pngDataUri(payload) : null, pr.getExpiresAt(),
                status, status == PaymentStatus.PENDING ? null : requests.qrRedirectUrl(paymentId, status));
    }

    /**
     * Skenirani QR kod: proverava format (IPS) i da li odgovara zahtevu koji čeka uplatu.
     *
     * @param payerAccountId račun prijavljenog klijenta
     */
    public QrPreviewResponse preview(Long payerAccountId, String payload) {
        IpsQr qr;
        try {
            qr = IpsQr.parse(payload);
        } catch (IpsQrException e) {
            throw new BankException(HttpStatus.BAD_REQUEST, "Neispravan IPS QR kod: " + e.getMessage());
        }
        PaymentRequest pr = Optional.ofNullable(qr.reference())
                .flatMap(paymentRequestRepository::findByQrReference)
                .filter(PaymentRequest::isQr)
                .orElseThrow(() -> new BankException(HttpStatus.NOT_FOUND,
                        "QR kod nije vezan za plaćanje koje čeka uplatu u ovoj banci"));
        Account merchant = merchant(pr);
        if (!qr.account().equals(merchant.getAccountNumber()) || qr.amountRsd().compareTo(pr.getAmountRsd()) != 0) {
            log.warn("Skeniran QR za {} se ne poklapa sa zahtevom (račun ili iznos)", pr.getPaymentId());
            throw new BankException(HttpStatus.CONFLICT, "Podaci u QR kodu se ne poklapaju sa nalogom za plaćanje");
        }
        requirePayable(pr);
        Account payer = accountRepository.findById(payerAccountId).orElseThrow();
        if (payer.getId().equals(merchant.getId())) {
            throw new BankException(HttpStatus.CONFLICT, "Ne možete platiti sa računa primaoca");
        }
        return new QrPreviewResponse(pr.getPaymentId(), merchant.getOwnerName(), merchant.getAccountNumber(),
                pr.getAmountRsd(), pr.getAmount(), pr.getCurrency(), qr.paymentCode(), qr.purpose(),
                qr.reference(), pr.getExpiresAt(), payer.getAccountNumber(), payer.availableBalance());
    }

    /**
     * Plaća QR zahtev sa računa prijavljenog klijenta. Jedan pokušaj (atomski, kao kod kartice):
     * dupli klik ili drugi telefon dobijaju 410.
     */
    public QrPayResponse pay(Long payerAccountId, UUID paymentId) {
        PaymentRequest pr = requests.findQrRequest(paymentId);
        if (accountRepository.findByMerchantId(pr.getMerchantId())
                .map(m -> m.getId().equals(payerAccountId)).orElse(false)) {
            throw new BankException(HttpStatus.CONFLICT, "Ne možete platiti sa računa primaoca");
        }
        if (!paymentRequestRepository.claimAttempt(paymentId, clock.instant())) {
            requirePayable(requests.findQrRequest(paymentId));
            throw new BankException(HttpStatus.GONE, PaymentRequestService.MSG_USED);
        }
        BankTransaction tx;
        try {
            tx = processor.process(pr.getId(), payerAccountId);
        } catch (RuntimeException e) {
            log.error("Greška pri plaćanju QR kodom {}", paymentId, e);
            tx = errors.recordError(pr.getId(), null);
        }
        PaymentStatus status = switch (tx.getStatus()) {
            case RESERVED -> PaymentStatus.RESERVED;
            case DECLINED -> PaymentStatus.DECLINED;
            case ERROR -> PaymentStatus.ERROR;
            case REFUNDED -> PaymentStatus.REFUNDED;
        };
        log.info("Plaćanje QR kodom {}: {} ({} RSD)", paymentId, status, pr.getAmountRsd());
        String message = switch (status) {
            case RESERVED -> MSG_RESERVED;
            case DECLINED -> MSG_DECLINED;
            default -> MSG_ERROR;
        };
        return new QrPayResponse(paymentId, status, message, pr.getAmountRsd(), tx.getGlobalTransactionId());
    }

    private void requirePayable(PaymentRequest pr) {
        if (pr.getStatus() == PaymentRequestStatus.USED) {
            throw new BankException(HttpStatus.GONE, PaymentRequestService.MSG_USED);
        }
        if (pr.getStatus() != PaymentRequestStatus.CREATED || PaymentRequestService.isPastExpiry(pr, clock.instant())) {
            throw new BankException(HttpStatus.GONE, PaymentRequestService.MSG_EXPIRED);
        }
    }

    private IpsQr ipsQr(PaymentRequest pr, Account merchant) {
        return IpsQr.transfer(merchant.getAccountNumber(), merchant.getOwnerName(), pr.getAmountRsd(),
                qrProperties.paymentCode(), qrProperties.purpose(), pr.getQrReference());
    }

    private Account merchant(PaymentRequest pr) {
        return accountRepository.findByMerchantId(pr.getMerchantId())
                .orElseThrow(() -> new IllegalStateException("Račun prodavca ne postoji za " + pr.getMerchantId()));
    }
}
