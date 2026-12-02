package com.example.acquirer_bank.repository;

import com.example.acquirer_bank.model.PaymentRequest;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface PaymentRequestRepository extends JpaRepository<PaymentRequest, Long> {

    Optional<PaymentRequest> findByPaymentId(UUID paymentId);

    Optional<PaymentRequest> findByMerchantIdAndStanAndPspTimestamp(
            String merchantId, String stan, Instant pspTimestamp);
}
