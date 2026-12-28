package com.example.psp_backend.payment.transaction;

import org.springframework.data.domain.Pageable;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Promene statusa su atomski UPDATE-i sa uslovom na trenutno stanje (vraćaju broj izmenjenih
 * redova), da dva istovremena zahteva ne bi oba prešla isti korak. Svaki podiže {@code version},
 * da učitan entitet ne bi kasnije prepisao promenu.
 */
public interface PspTransactionRepository extends JpaRepository<PspTransaction, Long> {

    Optional<PspTransaction> findByPspTransactionId(UUID pspTransactionId);

    /** refundacija i upit: samo transakcija ovog prodavca */
    Optional<PspTransaction> findByPspTransactionIdAndClientId(UUID pspTransactionId, Long clientId);

    /** idempotencija init-a: jedna transakcija po prodavcu i porudžbini */
    Optional<PspTransaction> findByClientIdAndMerchantOrderId(Long clientId, String merchantOrderId);

    /** upit statusa po GLOBAL_TRANSACTION_ID, samo među transakcijama tog prodavca */
    Optional<PspTransaction> findByClientIdAndGlobalTransactionId(Long clientId, String globalTransactionId);

    /** za checkout: transakcija zajedno sa prodavcem (ime, merchantId) */
    @Query("select t from PspTransaction t join fetch t.client where t.pspTransactionId = :id")
    Optional<PspTransaction> findWithClient(@Param("id") UUID pspTransactionId);

    /** kupac bira način plaćanja: samo ako nijedan nije izabran i rok nije istekao */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update PspTransaction t set t.paymentMethod = :code, t.updatedAt = :now, t.version = t.version + 1
            where t.id = :id and t.paymentMethod is null and t.status = com.example.psp_backend.payment.transaction.TransactionStatus.INITIATED and t.expiresAt > :now""")
    int claimMethod(@Param("id") Long id, @Param("code") String code, @Param("now") Instant now);

    /** plugin privremeno nedostupan: izbor se poništava, kupac može ponovo da bira */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update PspTransaction t set t.paymentMethod = null, t.updatedAt = :now, t.version = t.version + 1
            where t.id = :id and t.paymentMethod = :code and t.status = com.example.psp_backend.payment.transaction.TransactionStatus.INITIATED""")
    int releaseMethod(@Param("id") Long id, @Param("code") String code, @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update PspTransaction t set t.status = com.example.psp_backend.payment.transaction.TransactionStatus.REDIRECTED, t.paymentId = :paymentId, t.paymentUrl = :paymentUrl,
                t.stan = :stan, t.pspTimestamp = :pspTimestamp, t.updatedAt = :now, t.version = t.version + 1
            where t.id = :id and t.paymentMethod = :code and t.status = com.example.psp_backend.payment.transaction.TransactionStatus.INITIATED""")
    int markRedirected(@Param("id") Long id, @Param("code") String code, @Param("paymentId") String paymentId,
                       @Param("paymentUrl") String paymentUrl, @Param("stan") String stan,
                       @Param("pspTimestamp") Instant pspTimestamp, @Param("now") Instant now);

    /** plugin je trajno odbio init (pogrešna konfiguracija i sl.) */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update PspTransaction t set t.status = com.example.psp_backend.payment.transaction.TransactionStatus.ERROR, t.updatedAt = :now, t.version = t.version + 1
            where t.id = :id and t.paymentMethod = :code and t.status = com.example.psp_backend.payment.transaction.TransactionStatus.INITIATED""")
    int markInitError(@Param("id") Long id, @Param("code") String code, @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update PspTransaction t set t.status = com.example.psp_backend.payment.transaction.TransactionStatus.EXPIRED, t.updatedAt = :now, t.version = t.version + 1
            where t.id = :id and t.status = com.example.psp_backend.payment.transaction.TransactionStatus.INITIATED and t.expiresAt <= :now""")
    int expire(@Param("id") Long id, @Param("now") Instant now);

    @Query("select t.id from PspTransaction t where t.status = com.example.psp_backend.payment.transaction.TransactionStatus.INITIATED and t.expiresAt <= :now order by t.expiresAt")
    List<Long> findIdsToExpire(@Param("now") Instant now, Pageable page);

    /** za prelaz u završni status po javljanju plugina: red se zaključava (SELECT … FOR UPDATE) */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from PspTransaction t where t.pspTransactionId = :id")
    Optional<PspTransaction> findForUpdate(@Param("id") UUID pspTransactionId);

    /** REDIRECTED bez ishoda duže od roka; prvo one koje Core najduže nije proveravao */
    @Query("""
            select t.id from PspTransaction t
            where t.status = com.example.psp_backend.payment.transaction.TransactionStatus.REDIRECTED and t.updatedAt <= :cutoff
              and (t.pluginCheckedAt is null or t.pluginCheckedAt <= :checkedBefore)
            order by t.pluginCheckedAt asc nulls first, t.updatedAt asc""")
    List<Long> findRedirectedToCheck(@Param("cutoff") Instant cutoff, @Param("checkedBefore") Instant checkedBefore,
                                     Pageable page);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update PspTransaction t set t.pluginCheckedAt = :now where t.id = :id")
    int markPluginChecked(@Param("id") Long id, @Param("now") Instant now);

    /** REFUND_PENDING koje Core sme ponovo da pita; prvo one koje najduže nije proveravao */
    @Query("""
            select t.id from PspTransaction t
            where t.status = com.example.psp_backend.payment.transaction.TransactionStatus.REFUND_PENDING
              and (t.pluginCheckedAt is null or t.pluginCheckedAt <= :checkedBefore)
            order by t.pluginCheckedAt asc nulls first, t.updatedAt asc""")
    List<Long> findRefundPendingToCheck(@Param("checkedBefore") Instant checkedBefore, Pageable page);
}
