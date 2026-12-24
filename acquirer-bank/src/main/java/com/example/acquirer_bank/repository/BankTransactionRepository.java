package com.example.acquirer_bank.repository;

import com.example.acquirer_bank.model.BankTransaction;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface BankTransactionRepository extends JpaRepository<BankTransaction, Long> {

    Optional<BankTransaction> findByGlobalTransactionId(UUID globalTransactionId);

    Optional<BankTransaction> findByPaymentRequestId(Long paymentRequestId);
}
