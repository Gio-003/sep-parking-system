package com.example.qr_plugin.service;

import com.example.qr_plugin.dto.bank.BankTransactionStatus;
import com.example.qr_plugin.model.QrPayment;
import com.example.qr_plugin.model.QrPaymentStatus;
import com.example.qr_plugin.repository.QrPaymentRepository;
import com.example.qr_plugin.service.bank.BankClient;
import com.example.qr_plugin.service.core.CoreNotifier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.Optional;

/**
 * Jedini put kojim plaćanje dobija završni status: upit banci
 * ({@code GET /bank/api/transactions}). Povratak kupca, upit Core-a i reconciler samo pokreću ovu
 * proveru; statusu iz URL-a povratka se ne veruje.
 */
@Slf4j
@Service
public class BankStatusSync {

    private final QrPaymentRepository repository;
    private final BankClient bankClient;
    private final CoreNotifier coreNotifier;
    private final Clock clock;

    public BankStatusSync(QrPaymentRepository repository, BankClient bankClient, CoreNotifier coreNotifier,
                          Clock clock) {
        this.repository = repository;
        this.bankClient = bankClient;
        this.coreNotifier = coreNotifier;
        this.clock = clock;
    }

    public enum Outcome {
        /** Ovaj poziv je upisao završni status i pokrenuo javljanje Core-u. */
        APPLIED,
        /** Plaćanje je već imalo završni status (banka nije pitana, ili je neko drugi bio brži). */
        ALREADY_FINAL,
        /** Banka još nema ishod. */
        BANK_PENDING,
        /** Banka ne zna za zahtev (404). */
        BANK_UNKNOWN,
        /** Odgovor banke se ne odnosi na ovaj zahtev (PAYMENT_ID, iznos ili valuta); ništa nije upisano. */
        MISMATCH
    }

    public record SyncResult(QrPayment payment, Outcome outcome) {
        public boolean applied() {
            return outcome == Outcome.APPLIED;
        }
    }

    /** Kako se Core-u javlja status koji je ovaj poziv upisao. */
    public enum Notify {
        /** U pozadini, sa ponavljanjem (reconciler, upit Core-a). */
        ASYNC,
        /** Jedan pokušaj odmah, pa u pozadini ako ne uspe (povratak kupca: Core treba da zna pre preusmerenja). */
        SYNC_FIRST
    }

    /** @throws com.example.qr_plugin.service.bank.BankUnavailableException ako banka ne odgovori */
    public SyncResult sync(QrPayment payment) {
        return sync(payment, Notify.ASYNC);
    }

    /**
     * Pita banku i, ako banka ima ishod, upisuje ga; samo pozivalac koji ga je upisao javlja Core-u.
     * Već završeno plaćanje se ne proverava ponovo.
     *
     * @throws com.example.qr_plugin.service.bank.BankUnavailableException ako banka ne odgovori
     */
    public SyncResult sync(QrPayment payment, Notify notify) {
        if (payment.getStatus().isFinal()) {
            return new SyncResult(payment, Outcome.ALREADY_FINAL);
        }
        Optional<BankTransactionStatus> bankStatus = bankClient.getTransactionStatus(
                payment.getAcquirerMerchantId(), payment.getStan(), payment.getPspTimestamp());
        if (bankStatus.isEmpty()) {
            log.info("Banka ne zna za {} (STAN {})", payment.getPspTransactionId(), payment.getStan());
            return new SyncResult(payment, Outcome.BANK_UNKNOWN);
        }
        BankTransactionStatus s = bankStatus.get();
        if (!matches(payment, s)) {
            return new SyncResult(payment, Outcome.MISMATCH);
        }
        QrPaymentStatus status = s.status().toQrStatus();
        if (!status.isFinal()) {
            return new SyncResult(payment, Outcome.BANK_PENDING);
        }
        return apply(payment, status, s, notify);
    }

    /**
     * Upisuje završni status bez upita banci. Samo za slučaj kada je ishod poznat bez banke:
     * reconciler za init čiji zahtev banka nikad nije primila (ERROR).
     */
    public SyncResult applyWithoutBank(QrPayment payment, QrPaymentStatus status) {
        return apply(payment, status, null, Notify.ASYNC);
    }

    private SyncResult apply(QrPayment payment, QrPaymentStatus status, BankTransactionStatus s, Notify notify) {
        int updated = repository.applyFinalStatus(payment.getId(), status,
                s == null ? null : s.paymentId(),
                s == null ? null : s.globalTransactionId(),
                s == null ? null : s.acquirerTimestamp(),
                clock.instant());
        QrPayment current = repository.findById(payment.getId()).orElseThrow();
        if (updated == 1) {
            log.info("Plaćanje {}: {} (banka {}, GLOBAL_TRANSACTION_ID {})", current.getPspTransactionId(),
                    status, s == null ? "-" : s.status(), s == null ? null : s.globalTransactionId());
            if (notify == Notify.SYNC_FIRST && coreNotifier.deliver(current.getId(), 1)) {
                current = repository.findById(payment.getId()).orElseThrow();
            } else {
                coreNotifier.notifyAsync(current.getId());
            }
            return new SyncResult(current, Outcome.APPLIED);
        }
        if (current.getStatus() != status) {
            log.error("Plaćanje {} je već {}, a sada je utvrđeno {}; status se ne menja",
                    current.getPspTransactionId(), current.getStatus(), status);
        }
        return new SyncResult(current, Outcome.ALREADY_FINAL);
    }

    /** Odgovor banke mora da se odnosi na isti zahtev: isti PAYMENT_ID (ako ga znamo), iznos i valuta. */
    private static boolean matches(QrPayment payment, BankTransactionStatus s) {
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
