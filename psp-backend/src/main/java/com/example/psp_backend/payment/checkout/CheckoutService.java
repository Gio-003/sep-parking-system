package com.example.psp_backend.payment.checkout;

import com.example.psp_backend.common.exception.BusinessException;
import com.example.psp_backend.payment.checkout.OfferedMethods.Offered;
import com.example.psp_backend.payment.plugin.PluginClient;
import com.example.psp_backend.payment.plugin.PluginClient.InitOutcome;
import com.example.psp_backend.payment.plugin.PluginClient.Rejected;
import com.example.psp_backend.payment.plugin.PluginClient.Success;
import com.example.psp_backend.payment.plugin.PluginInitRequest;
import com.example.psp_backend.payment.plugin.PluginInitResponse;
import com.example.psp_backend.payment.transaction.PspTransaction;
import com.example.psp_backend.payment.transaction.PspTransactionRepository;
import com.example.psp_backend.payment.transaction.TransactionStatus;
import com.example.psp_backend.payment.transaction.TransactionTransitions;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * Stranica za izbor načina plaćanja (psp-checkout).
 * <p>
 * Izbor metode: (1) atomski se zauzme metoda ({@code paymentMethod}), (2) van DB transakcije se
 * pozove plugin, (3) atomski prelaz u REDIRECTED sa {@code paymentUrl}. Init plugina je
 * idempotentan po {@code pspTransactionId}, pa dva istovremena izbora iste metode dobiju istu
 * formu. Druga metoda posle izbora daje 409 (u KT1 jedna metoda po transakciji).
 * <p>
 * Plugin privremeno nedostupan: izbor se poništava, kupac može ponovo. Plugin trajno odbio
 * (pogrešna konfiguracija): transakcija ide u ERROR.
 * <p>
 * Istek se proverava lenjo pri svakom pozivu (i periodično, {@code TransactionExpiryJob}).
 */
@Service
public class CheckoutService {

    private final PspTransactionRepository transactions;
    private final TransactionTransitions transitions;
    private final OfferedMethods offered;
    private final PluginClient plugins;
    private final Clock clock;

    public CheckoutService(PspTransactionRepository transactions, TransactionTransitions transitions,
                           OfferedMethods offered, PluginClient plugins, Clock clock) {
        this.transactions = transactions;
        this.transitions = transitions;
        this.offered = offered;
        this.plugins = plugins;
        this.clock = clock;
    }

    public record Choice(String paymentMethod, String paymentUrl) {
    }

    public CheckoutView view(UUID id) {
        PspTransaction t = load(id);
        List<CheckoutView.MethodView> methods = t.getStatus() == TransactionStatus.INITIATED
                ? offered.forClient(t.getClient().getId()).stream()
                        .map(o -> new CheckoutView.MethodView(o.code(), o.name())).toList()
                : List.of();
        return new CheckoutView(t.getPspTransactionId(), t.getClient().getName(),
                t.getAmount().setScale(2, RoundingMode.UNNECESSARY), t.getCurrency(), t.getStatus(),
                t.getExpiresAt(), t.getPaymentMethod(),
                t.getStatus() == TransactionStatus.REDIRECTED ? t.getPaymentUrl() : null, methods);
    }

    public Choice choose(UUID id, String rawCode) {
        String code = rawCode.toUpperCase(Locale.ROOT);
        PspTransaction t = load(id);
        Choice done = alreadyDecided(t, code);
        if (done != null) {
            return done;
        }
        Offered method = offered.find(t.getClient().getId(), code)
                .orElseThrow(() -> new BusinessException(HttpStatus.BAD_REQUEST, "Način plaćanja nije dostupan"));

        if (t.getPaymentMethod() == null && !transitions.claimMethod(t.getId(), code, Instant.now(clock))) {
            // neko je u međuvremenu izabrao metodu ili je rok istekao
            t = load(id);
            done = alreadyDecided(t, code);
            if (done != null) {
                return done;
            }
        }

        InitOutcome outcome = plugins.init(code, new PluginInitRequest(t.getPspTransactionId(),
                t.getClient().getMerchantId(), t.getAmount().setScale(2, RoundingMode.UNNECESSARY),
                t.getCurrency(), method.config()));
        Instant now = Instant.now(clock);
        if (outcome instanceof Success s) {
            return redirected(t, code, s.response(), now);
        }
        BusinessException failure;
        if (outcome instanceof Rejected r) {
            failure = new BusinessException(HttpStatus.BAD_GATEWAY, "Plaćanje ovim načinom trenutno nije moguće");
            if (transitions.markInitError(t.getId(), code, "init odbijen (" + r.status() + ")", now)) {
                throw failure;
            }
        } else {
            failure = new BusinessException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Servis za plaćanje trenutno nije dostupan, pokušajte ponovo");
            if (transitions.releaseMethod(t.getId(), code, now)) {
                throw failure;
            }
        }
        // prelaz nije prošao: istovremeni zahtev je već upisao formu, ili je transakcija istekla
        Choice after = alreadyDecided(load(id), code);
        if (after != null) {
            return after;
        }
        throw failure;
    }

    private Choice redirected(PspTransaction t, String code, PluginInitResponse r, Instant now) {
        Instant pspTimestamp = r.pspTimestamp() == null ? null : r.pspTimestamp().truncatedTo(ChronoUnit.MICROS);
        if (transitions.markRedirected(t.getId(), code, r.paymentId(), r.paymentUrl(), r.stan(), pspTimestamp, now)) {
            return new Choice(code, r.paymentUrl());
        }
        // istovremeni izbor iste metode je već upisao formu, ili je transakcija u međuvremenu istekla
        Choice after = alreadyDecided(load(t.getPspTransactionId()), code);
        if (after != null) {
            return after;
        }
        throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE,
                "Servis za plaćanje trenutno nije dostupan, pokušajte ponovo");
    }

    /**
     * Ishod kad o transakciji više ne odlučuje ovaj zahtev: ista metoda sa formom → ista forma;
     * istekla → 410; završena ili druga metoda → 409. null znači da se može nastaviti.
     */
    private static Choice alreadyDecided(PspTransaction t, String code) {
        TransactionStatus status = t.getStatus();
        if (status == TransactionStatus.EXPIRED) {
            throw new BusinessException(HttpStatus.GONE, "Rok za plaćanje je istekao");
        }
        if (t.getPaymentMethod() != null && !t.getPaymentMethod().equals(code)) {
            throw new BusinessException(HttpStatus.CONFLICT, "Način plaćanja je već izabran");
        }
        if (status == TransactionStatus.REDIRECTED) {
            return new Choice(code, t.getPaymentUrl());
        }
        if (status.isFinal() || status == TransactionStatus.REFUND_PENDING) {
            throw new BusinessException(HttpStatus.CONFLICT, "Plaćanje je završeno");
        }
        return null;
    }

    /** za povratak kupca: transakcija sa prodavcem (posle lenjog isteka), ako postoji */
    public Optional<PspTransaction> findForReturn(UUID id) {
        try {
            return Optional.of(load(id));
        } catch (BusinessException e) {
            return Optional.empty();
        }
    }

    /** transakcija sa prodavcem; usput je proglasi isteklom ako je rok prošao */
    private PspTransaction load(UUID id) {
        PspTransaction t = transactions.findWithClient(id)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "Plaćanje ne postoji"));
        Instant now = Instant.now(clock);
        if (t.getStatus() == TransactionStatus.INITIATED && !t.getExpiresAt().isAfter(now)
                && transitions.expire(t.getId(), now)) {
            t = transactions.findWithClient(id).orElseThrow();
        }
        return t;
    }
}
