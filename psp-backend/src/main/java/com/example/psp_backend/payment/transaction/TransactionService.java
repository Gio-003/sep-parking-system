package com.example.psp_backend.payment.transaction;

import com.example.psp_backend.common.exception.BusinessException;
import com.example.psp_backend.payment.error.InvalidFieldException;
import com.example.psp_backend.repository.ClientRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

/**
 * Pokretanje transakcije i upit statusa za prodavca (/api/v1/transactions).
 * <p>
 * Init je idempotentan po {@code client + merchantOrderId}. Namerno nije {@code @Transactional}:
 * upis ide u svoju DB transakciju, pa kad dva ista zahteva stignu istovremeno, onaj koji izgubi
 * na jedinstvenom ključu može posle rollback-a da pročita pobednikov red i vrati ga kao ponovljen.
 */
@Service
public class TransactionService {

    private static final Logger log = LoggerFactory.getLogger(TransactionService.class);

    static final Duration MAX_FUTURE_SKEW = Duration.ofMinutes(5);
    static final Duration MAX_AGE = Duration.ofHours(24);

    private final PspTransactionRepository transactions;
    private final TransactionEventRepository events;
    private final ClientRepository clients;
    private final TransactionProperties properties;
    private final TransactionTemplate tx;
    private final Clock clock;

    public TransactionService(PspTransactionRepository transactions, TransactionEventRepository events,
                              ClientRepository clients, TransactionProperties properties,
                              TransactionTemplate tx, Clock clock) {
        this.transactions = transactions;
        this.events = events;
        this.clients = clients;
        this.properties = properties;
        this.tx = tx;
        this.clock = clock;
    }

    /** podaci init-a, već prošli Bean Validation */
    public record InitCommand(String merchantOrderId, BigDecimal amount, String currency, Instant merchantTimestamp) {
    }

    /** {@code created} je false kad je zahtev ponovljen i vraćena je postojeća transakcija */
    public record InitResult(PspTransaction transaction, boolean created) {
    }

    public InitResult init(Long clientId, InitCommand command) {
        Instant now = Instant.now(clock);
        checkMerchantTimestamp(command.merchantTimestamp(), now);
        BigDecimal amount = command.amount().setScale(2, RoundingMode.UNNECESSARY);

        Optional<PspTransaction> existing = transactions.findByClientIdAndMerchantOrderId(clientId, command.merchantOrderId());
        if (existing.isPresent()) {
            return repeated(existing.get(), amount, command.currency());
        }
        try {
            PspTransaction created = tx.execute(status -> create(clientId, command, amount, now));
            log.info("Nova transakcija {} (clientId={}, merchantOrderId={}, {} {})", created.getPspTransactionId(),
                    clientId, command.merchantOrderId(), amount.toPlainString(), command.currency());
            return new InitResult(created, true);
        } catch (DataIntegrityViolationException e) {
            // istovremeni init sa istim merchantOrderId: drugi zahtev je upisao red pre nas
            PspTransaction winner = transactions.findByClientIdAndMerchantOrderId(clientId, command.merchantOrderId())
                    .orElseThrow(() -> e);
            return repeated(winner, amount, command.currency());
        }
    }

    public PspTransaction findByMerchantOrderId(Long clientId, String merchantOrderId) {
        return transactions.findByClientIdAndMerchantOrderId(clientId, merchantOrderId)
                .orElseThrow(TransactionService::notFound);
    }

    public PspTransaction findByGlobalTransactionId(Long clientId, String globalTransactionId) {
        return transactions.findByClientIdAndGlobalTransactionId(clientId, globalTransactionId)
                .orElseThrow(TransactionService::notFound);
    }

    public String paymentPageUrl(PspTransaction transaction) {
        return properties.paymentPageUrl(transaction.getPspTransactionId());
    }

    private PspTransaction create(Long clientId, InitCommand command, BigDecimal amount, Instant now) {
        PspTransaction transaction = transactions.saveAndFlush(PspTransaction.builder()
                .pspTransactionId(UUID.randomUUID())
                .client(clients.getReferenceById(clientId))
                .merchantOrderId(command.merchantOrderId())
                .merchantTimestamp(command.merchantTimestamp().truncatedTo(ChronoUnit.MICROS))
                .amount(amount)
                .currency(command.currency())
                .status(TransactionStatus.INITIATED)
                .expiresAt(now.plus(properties.selectionTimeout()))
                .createdAt(now)
                .updatedAt(now)
                .build());
        events.save(TransactionEvent.builder()
                .transaction(transaction)
                .toStatus(TransactionStatus.INITIATED)
                .source(EventSource.MERCHANT)
                .occurredAt(now)
                .build());
        return transaction;
    }

    private static InitResult repeated(PspTransaction existing, BigDecimal amount, String currency) {
        if (existing.getAmount().compareTo(amount) != 0 || !existing.getCurrency().equals(currency)) {
            throw new BusinessException(HttpStatus.CONFLICT,
                    "Porudžbina sa ovim merchantOrderId već postoji sa drugim iznosom ili valutom");
        }
        return new InitResult(existing, false);
    }

    private static void checkMerchantTimestamp(Instant merchantTimestamp, Instant now) {
        if (merchantTimestamp.isAfter(now.plus(MAX_FUTURE_SKEW))) {
            throw new InvalidFieldException("merchantTimestamp", "Vreme porudžbine je u budućnosti");
        }
        if (merchantTimestamp.isBefore(now.minus(MAX_AGE))) {
            throw new InvalidFieldException("merchantTimestamp", "Vreme porudžbine je starije od 24 h");
        }
    }

    private static BusinessException notFound() {
        return new BusinessException(HttpStatus.NOT_FOUND, "Transakcija ne postoji");
    }
}
