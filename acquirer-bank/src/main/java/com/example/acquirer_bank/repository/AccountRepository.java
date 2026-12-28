package com.example.acquirer_bank.repository;

import com.example.acquirer_bank.model.Account;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Optional;

public interface AccountRepository extends JpaRepository<Account, Long> {

    Optional<Account> findByMerchantId(String merchantId);

    Optional<Account> findByAccountNumber(String accountNumber);

    /**
     * Rezerviše sredstva jednim atomskim UPDATE-om: provera raspoloživog stanja i povećanje
     * rezervacije su u istoj naredbi, pa baza (zaključavanjem reda) sama serijalizuje
     * konkurentna plaćanja sa istog računa. Nema čitanja pa pisanja, ni ponavljanja pokušaja.
     * <p>
     * {@code version} se takođe povećava, da bi neka druga izmena istog računa koja koristi
     * optimističko zaključavanje ({@code @Version}) primetila promenu umesto da prepiše
     * rezervaciju zastarelom vrednošću.
     * <p>
     * Menja se samo račun kupca; račun prodavca se pri rezervaciji ne dira.
     *
     * @param amount iznos u valuti računa, mora biti pozitivan
     * @return true ako je rezervisano; false ako nema dovoljno sredstava ili račun ne postoji
     */
    @Transactional
    default boolean reserve(Long accountId, BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("Iznos rezervacije mora biti pozitivan");
        }
        return tryReserve(accountId, amount) == 1;
    }

    /** Ne zvati direktno; koristiti {@link #reserve(Long, BigDecimal)} koji proverava iznos. */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE Account a
               SET a.reservedAmount = a.reservedAmount + :amount,
                   a.version = a.version + 1
             WHERE a.id = :accountId
               AND a.balance - a.reservedAmount >= :amount
            """)
    int tryReserve(@Param("accountId") Long accountId, @Param("amount") BigDecimal amount);

    /**
     * Otpušta rezervaciju jednim atomskim UPDATE-om. {@code reserved_amount} pada samo ako je
     * na računu još uvek rezervisano bar toliko, pa ponovljena refundacija ne može da ode ispod nule.
     *
     * @return true ako je ovaj poziv smanjio rezervaciju
     */
    @Transactional
    default boolean release(Long accountId, BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("Iznos otpuštanja mora biti pozitivan");
        }
        return tryRelease(accountId, amount) == 1;
    }

    /** Ne zvati direktno; koristiti {@link #release(Long, BigDecimal)}. */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE Account a
               SET a.reservedAmount = a.reservedAmount - :amount,
                   a.version = a.version + 1
             WHERE a.id = :accountId
               AND a.reservedAmount >= :amount
            """)
    int tryRelease(@Param("accountId") Long accountId, @Param("amount") BigDecimal amount);
}
