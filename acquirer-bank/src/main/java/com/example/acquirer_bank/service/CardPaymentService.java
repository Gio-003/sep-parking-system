package com.example.acquirer_bank.service;

import com.example.acquirer_bank.dto.BankCallback;
import com.example.acquirer_bank.dto.CardPaymentRequest;
import com.example.acquirer_bank.dto.CardPaymentResponse;
import com.example.acquirer_bank.dto.PaymentStatus;
import com.example.acquirer_bank.model.BankTransaction;
import com.example.acquirer_bank.model.PaymentRequest;
import com.example.acquirer_bank.repository.PaymentRequestRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * Plaćanje karticom (POST /bank/pay/{paymentId}), namerno bez sopstvene transakcije:
 * <ol>
 *   <li>atomski troši jedini pokušaj (commit odmah),</li>
 *   <li>obrađuje karticu u zasebnoj transakciji ({@link CardPaymentProcessor}),</li>
 *   <li>tek posle commit-a ishoda šalje callback PSP-u.</li>
 * </ol>
 * Format podataka kartice (Luhn, MM/YY, CVV, ime) je već proveren validacijom zahteva i takva
 * greška ne troši pokušaj.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CardPaymentService {

    static final String MSG_RESERVED = "Plaćanje je uspešno";
    static final String MSG_DECLINED = "Plaćanje je odbijeno. Proverite podatke kartice ili stanje na računu.";
    static final String MSG_ERROR = "Došlo je do greške pri obradi plaćanja.";

    private final PaymentRequestRepository paymentRequestRepository;
    private final PaymentRequestService paymentRequestService;
    private final CardPaymentProcessor processor;
    private final PspCallbackClient callbackClient;
    private final Clock clock;

    public CardPaymentResponse pay(UUID paymentId, CardPaymentRequest cardData) {
        PaymentRequest pr = paymentRequestService.findCardRequest(paymentId);
        if (!paymentRequestRepository.claimAttempt(paymentId, clock.instant())) {
            // drugi pokušaj, dupli klik ili istekla forma; stanje se čita ponovo posle UPDATE-a
            throw paymentRequestService.goneException(paymentRequestService.findByPaymentId(paymentId));
        }

        BankTransaction tx = null;
        try {
            tx = processor.process(pr.getId(), cardData);
        } catch (RuntimeException e) {
            // poruke izuzetaka ne sadrže podatke kartice; PAN se ne loguje
            log.error("Greška pri obradi plaćanja {} (kartica ****{})", paymentId, cardData.panLast4(), e);
            try {
                tx = processor.recordError(pr.getId(), cardData.panLast4());
            } catch (RuntimeException inner) {
                // ni ERROR nije upisan; upit za status će posle processing-timeout-a vratiti ERROR
                log.error("Ni ERROR ishod nije upisan za plaćanje {}", paymentId, inner);
            }
        }

        PaymentStatus status = tx == null ? PaymentStatus.ERROR : toPaymentStatus(tx);
        Instant acquirerTimestamp = tx == null ? clock.instant() : tx.getAcquirerTimestamp();
        log.info("Plaćanje {}: {}{} (kartica ****{})", paymentId, status,
                tx != null && tx.getDeclineReason() != null ? " [" + tx.getDeclineReason() + "]" : "",
                cardData.panLast4());

        callbackClient.send(new BankCallback(pr.getMerchantId(), pr.getStan(), pr.getPspTimestamp(),
                paymentId, status, tx == null ? null : tx.getGlobalTransactionId(), acquirerTimestamp));

        return new CardPaymentResponse(paymentId, status, message(status),
                paymentRequestService.redirectUrl(paymentId, status));
    }

    private static PaymentStatus toPaymentStatus(BankTransaction tx) {
        return switch (tx.getStatus()) {
            case RESERVED -> PaymentStatus.RESERVED;
            case DECLINED -> PaymentStatus.DECLINED;
            case ERROR -> PaymentStatus.ERROR;
            case REFUNDED -> PaymentStatus.REFUNDED;
        };
    }

    private static String message(PaymentStatus status) {
        return switch (status) {
            case RESERVED -> MSG_RESERVED;
            case DECLINED -> MSG_DECLINED;
            default -> MSG_ERROR;
        };
    }
}
