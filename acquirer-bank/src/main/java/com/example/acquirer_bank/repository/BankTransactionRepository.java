package com.example.acquirer_bank.repository;

import com.example.acquirer_bank.model.BankTransaction;
import com.example.acquirer_bank.model.BankTransactionStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

public interface BankTransactionRepository extends JpaRepository<BankTransaction, Long> {

    Optional<BankTransaction> findByGlobalTransactionId(UUID globalTransactionId);

    Optional<BankTransaction> findByPaymentRequestId(Long paymentRequestId);

    @EntityGraph(attributePaths = {"paymentRequest"})
    @Query("SELECT t FROM BankTransaction t WHERE t.id = :id")
    Optional<BankTransaction> findFetchedById(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @EntityGraph(attributePaths = {"paymentRequest", "payerAccount"})
    @Query("SELECT t FROM BankTransaction t WHERE t.globalTransactionId = :globalTransactionId")
    Optional<BankTransaction> findForUpdateByGlobalTransactionId(@Param("globalTransactionId") UUID globalTransactionId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @EntityGraph(attributePaths = {"paymentRequest", "payerAccount"})
    @Query("SELECT t FROM BankTransaction t WHERE t.paymentRequest.id = :paymentRequestId")
    Optional<BankTransaction> findForUpdateByPaymentRequestId(@Param("paymentRequestId") Long paymentRequestId);

    /**
     * RESERVED → REFUNDED samo ako je red i dalje RESERVED. Od dva istovremena refund zahteva
     * baza propušta tačno jedan; drugi vidi 0 i vraća isti ishod bez ponovnog otpuštanja.
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE BankTransaction t
               SET t.status = :refunded
             WHERE t.id = :id
               AND t.status = :reserved
            """)
    int markRefunded(@Param("id") Long id,
                     @Param("reserved") BankTransactionStatus reserved,
                     @Param("refunded") BankTransactionStatus refunded);
}
