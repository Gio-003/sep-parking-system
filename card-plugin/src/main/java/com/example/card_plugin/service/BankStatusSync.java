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
 * ({@code GET /bank/api/transactions}). Callback banke, povratak kupca, upit Core-a i reconciler
 * samo pokreću ovu proveru; sadržaju callback-a i statusu iz URL-a se ne veruje (ostaje i posle mTLS-a).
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

    public record SyncResult(CardPayment payment, Outcome outcome) {
        public boolean applied() {
            return outcome == Outcome.APPLIED;
        }
    }

    /** Kako se Core-u javlja status koji je ovaj poziv upisao. */
    public enum Notify {
        /** U pozadini, sa ponavljanjem (callback, reconciler, upit Core-a). */
        ASYNC,
        /** Jedan pokušaj odmah, pa u pozadini ako ne uspe (povratak kupca: Core treba da zna pre preusmerenja). */
        SYNC_FIRST
    }

    /** @throws com.example.card_plugin.service.bank.BankUnavailableException ako banka ne odgovori */
    public SyncResult sync(CardPayment payment) {
        return sync(payment, Notify.ASYNC);
    }

    /**
     * Pita banku i, ako banka ima ishod, upisuje ga; samo pozivalac koji ga je upisao javlja Core-u.
     * Završni statusi se ne proveravaju ponovo, osim {@code REFUND_PENDING}. Ponovljen callback
     * sme da pita banku i za {@code SUCCESS}. Bankin {@code REFUNDED} prelazi u REFUNDED i ne
     * vraća se u SUCCESS ni u ERROR.
     *
     * @throws com.example.card_plugin.service.bank.BankUnavailableException ako banka ne odgovori
     */
    public SyncResult sync(CardPayment payment, Notify notify) {
        return sync(payment, notify, false);
    }

    /**
     * Kao {@link #sync(CardPayment, Notify)}, ali ponovljen callback posle {@code SUCCESS} i dalje
     * pita banku. GET statusa, povratak kupca i reconciler to ne rade.
     */
    public SyncResult syncAfterCallback(CardPayment payment) {
        return sync(payment, Notify.ASYNC, true);
    }

    /**
     * Posle odbijene refundacije: pita banku i za {@code SUCCESS}, da već urađena refundacija
     * ne ostane neupisana.
     */
    public SyncResult confirmRefund(CardPayment payment) {
        return sync(payment, Notify.ASYNC, true);
    }

    private SyncResult sync(CardPayment payment, Notify notify, boolean recheckSuccess) {
        boolean watchRefund = payment.getStatus().watchesRefund()
                || (recheckSuccess && payment.getStatus() == CardPaymentStatus.SUCCESS);
        if (payment.getStatus().isFinal() && !watchRefund) {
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
        CardPaymentStatus status = s.status().toCardStatus();
        if (watchRefund) {
            if (status == CardPaymentStatus.REFUNDED) {
                return applyRefunded(payment, notify);
            }
            // RESERVED ostaje SUCCESS/REFUND_PENDING; ERROR/DECLINED se ne upisuju unazad
            return new SyncResult(payment, Outcome.ALREADY_FINAL);
        }
        if (!status.isFinal()) {
            return new SyncResult(payment, Outcome.BANK_PENDING);
        }
        return apply(payment, status, s, notify);
    }

    /** SUCCESS/REFUND_PENDING → REFUNDED i javljanje Core-u. */
    public SyncResult applyRefunded(CardPayment payment, Notify notify) {
        int updated = repository.markRefunded(payment.getId(), clock.instant());
        CardPayment current = repository.findById(payment.getId()).orElseThrow();
        if (updated == 1) {
            log.info("Plaćanje {}: REFUNDED (banka REFUNDED)", current.getPspTransactionId());
            if (notify == Notify.SYNC_FIRST && coreNotifier.deliver(current.getId(), 1)) {
                current = repository.findById(payment.getId()).orElseThrow();
            } else {
                coreNotifier.notifyAsync(current.getId());
            }
            return new SyncResult(current, Outcome.APPLIED);
        }
        return new SyncResult(current, Outcome.ALREADY_FINAL);
    }

    /**
     * Upisuje završni status bez upita banci. Samo za slučaj kada je ishod poznat bez banke:
     * reconciler za init čiji zahtev banka nikad nije primila (ERROR).
     */
    public SyncResult applyWithoutBank(CardPayment payment, CardPaymentStatus status) {
        return apply(payment, status, null, Notify.ASYNC);
    }

    private SyncResult apply(CardPayment payment, CardPaymentStatus status, BankTransactionStatus s, Notify notify) {
        int updated = repository.applyFinalStatus(payment.getId(), status,
                s == null ? null : s.paymentId(),
                s == null ? null : s.globalTransactionId(),
                s == null ? null : s.acquirerTimestamp(),
                clock.instant());
        CardPayment current = repository.findById(payment.getId()).orElseThrow();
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
