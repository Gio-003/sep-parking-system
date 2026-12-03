package com.example.card_plugin.service;

import com.example.card_plugin.dto.bank.BankTransactionStatus;
import com.example.card_plugin.model.CardPayment;
import com.example.card_plugin.model.CardPaymentStatus;
import com.example.card_plugin.repository.CardPaymentRepository;
import com.example.card_plugin.service.bank.BankClient;
import com.example.card_plugin.service.core.CoreNotifier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.Optional;

/**
 * Jedini put kojim plaćanje dobija završni status: upit banci
 * ({@code GET /bank/api/transactions}). Callback banke, povratak kupca i reconciler samo
 * pokreću ovu proveru; sadržaju callback-a i statusu iz URL-a se ne veruje (ostaje i posle mTLS-a).
 */
@Slf4j
@Service
public class BankStatusSync {

    private final CardPaymentRepository repository;
    private final BankClient bankClient;
    private final CoreNotifier coreNotifier;
    private final Clock clock;

    public BankStatusSync(CardPaymentRepository repository, BankClient bankClient, CoreNotifier coreNotifier,
                          Clock clock) {
        this.repository = repository;
        this.bankClient = bankClient;
        this.coreNotifier = coreNotifier;
        this.clock = clock;
    }

    /** @param applied true ako je ovaj poziv upisao završni status (pa je on pokrenuo javljanje Core-u) */
    public record SyncResult(CardPayment payment, boolean applied) {
    }

    /**
     * Pita banku i, ako banka ima ishod, upisuje ga i (samo pozivalac koji ga je upisao) pokreće
     * javljanje Core-u u pozadini. Već završeno plaćanje se ne proverava ponovo.
     *
     * @throws com.example.card_plugin.service.bank.BankUnavailableException ako banka ne odgovori
     */
    public SyncResult sync(CardPayment payment) {
        if (payment.getStatus().isFinal()) {
            return new SyncResult(payment, false);
        }
        Optional<BankTransactionStatus> bankStatus = bankClient.getTransactionStatus(
                payment.getAcquirerMerchantId(), payment.getStan(), payment.getPspTimestamp());
        if (bankStatus.isEmpty()) {
            log.info("Banka ne zna za {} (STAN {})", payment.getPspTransactionId(), payment.getStan());
            return new SyncResult(payment, false);
        }
        BankTransactionStatus s = bankStatus.get();
        if (!matches(payment, s)) {
            return new SyncResult(payment, false);
        }
        CardPaymentStatus status = s.status().toCardStatus();
        if (!status.isFinal()) {
            return new SyncResult(payment, false);
        }

        int updated = repository.applyFinalStatus(payment.getId(), status, s.paymentId(),
                s.globalTransactionId(), s.acquirerTimestamp(), clock.instant());
        CardPayment current = repository.findById(payment.getId()).orElseThrow();
        if (updated == 1) {
            log.info("Plaćanje {}: {} (banka {}, GLOBAL_TRANSACTION_ID {})", current.getPspTransactionId(),
                    status, s.status(), s.globalTransactionId());
            coreNotifier.notifyAsync(current.getId());
            return new SyncResult(current, true);
        }
        if (current.getStatus() != status) {
            log.error("Plaćanje {} je već {}, a banka sada kaže {}; status se ne menja",
                    current.getPspTransactionId(), current.getStatus(), s.status());
        }
        return new SyncResult(current, false);
    }

    /** Odgovor banke mora da se odnosi na isti zahtev: isti PAYMENT_ID (ako ga znamo), iznos i valuta. */
    private static boolean matches(CardPayment payment, BankTransactionStatus s) {
        boolean ok = s.status() != null
                && (payment.getPaymentId() == null || payment.getPaymentId().equals(s.paymentId()))
                && s.amount() != null && payment.getAmount().compareTo(s.amount()) == 0
                && payment.getCurrency().equals(s.currency());
        if (!ok) {
            log.error("Odgovor banke za {} (STAN {}) se ne poklapa sa zahtevom (PAYMENT_ID, iznos ili valuta); "
                    + "status se ne upisuje", payment.getPspTransactionId(), payment.getStan());
        }
        return ok;
    }
}
