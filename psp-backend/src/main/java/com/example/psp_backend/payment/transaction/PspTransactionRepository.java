package com.example.psp_backend.payment.transaction;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface PspTransactionRepository extends JpaRepository<PspTransaction, Long> {

    Optional<PspTransaction> findByPspTransactionId(UUID pspTransactionId);

    /** idempotencija init-a: jedna transakcija po prodavcu i porudžbini */
    Optional<PspTransaction> findByClientIdAndMerchantOrderId(Long clientId, String merchantOrderId);

    /** upit statusa po GLOBAL_TRANSACTION_ID, samo među transakcijama tog prodavca */
    Optional<PspTransaction> findByClientIdAndGlobalTransactionId(Long clientId, String globalTransactionId);
}
