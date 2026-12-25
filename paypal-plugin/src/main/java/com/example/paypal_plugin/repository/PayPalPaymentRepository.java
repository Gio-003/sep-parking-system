package com.example.paypal_plugin.repository;

import com.example.paypal_plugin.model.CoreNotifyResult;
import com.example.paypal_plugin.model.PayPalPayment;
import com.example.paypal_plugin.model.PayPalPaymentStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Svi prelazi statusa su atomski UPDATE sa uslovom na trenutni status. */
public interface PayPalPaymentRepository extends JpaRepository<PayPalPayment, Long> {

    Optional<PayPalPayment> findByPspTransactionId(UUID pspTransactionId);

    Optional<PayPalPayment> findByOrderId(String orderId);

    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE PayPalPayment p SET p.orderId = :orderId, p.paymentUrl = :url,
                   p.status = com.example.paypal_plugin.model.PayPalPaymentStatus.PENDING, p.updatedAt = :now, p.version = p.version + 1
             WHERE p.id = :id AND p.status = com.example.paypal_plugin.model.PayPalPaymentStatus.INITIATED
            """)
    int markPending(@Param("id") Long id, @Param("orderId") String orderId, @Param("url") String url,
                    @Param("now") Instant now);

    /** PENDING → CAPTURING; samo pozivalac koji dobije 1 sme prvi da pozove capture */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE PayPalPayment p SET p.status = com.example.paypal_plugin.model.PayPalPaymentStatus.CAPTURING, p.updatedAt = :now, p.version = p.version + 1
             WHERE p.id = :id AND p.status = com.example.paypal_plugin.model.PayPalPaymentStatus.PENDING
            """)
    int claimCapture(@Param("id") Long id, @Param("now") Instant now);

    /** Upis završnog statusa samo ako je red još u očekivanom statusu */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE PayPalPayment p SET p.status = :status, p.captureId = :captureId,
                   p.capturedAt = :capturedAt, p.updatedAt = :now, p.version = p.version + 1
             WHERE p.id = :id AND p.status = :expected
            """)
    int finish(@Param("id") Long id, @Param("expected") PayPalPaymentStatus expected,
               @Param("status") PayPalPaymentStatus status, @Param("captureId") String captureId,
               @Param("capturedAt") Instant capturedAt, @Param("now") Instant now);

    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE PayPalPayment p SET p.coreNotifyAttempts = p.coreNotifyAttempts + 1 WHERE p.id = :id")
    int incrementCoreNotifyAttempts(@Param("id") Long id);

    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE PayPalPayment p SET p.coreNotifiedAt = :now, p.coreNotifyResult = :result,
                   p.version = p.version + 1
             WHERE p.id = :id AND p.coreNotifiedAt IS NULL
            """)
    int markCoreNotified(@Param("id") Long id, @Param("result") CoreNotifyResult result, @Param("now") Instant now);

    @Query("""
            SELECT p FROM PayPalPayment p
             WHERE p.status IN (com.example.paypal_plugin.model.PayPalPaymentStatus.INITIATED, com.example.paypal_plugin.model.PayPalPaymentStatus.PENDING, com.example.paypal_plugin.model.PayPalPaymentStatus.CAPTURING)
             ORDER BY p.updatedAt
            """)
    List<PayPalPayment> findUnresolved(Pageable page);

    @Query("""
            SELECT p FROM PayPalPayment p
             WHERE p.status NOT IN (com.example.paypal_plugin.model.PayPalPaymentStatus.INITIATED, com.example.paypal_plugin.model.PayPalPaymentStatus.PENDING, com.example.paypal_plugin.model.PayPalPaymentStatus.CAPTURING)
               AND p.coreNotifiedAt IS NULL AND p.updatedAt < :before
             ORDER BY p.id
            """)
    List<PayPalPayment> findUndelivered(@Param("before") Instant before, Pageable page);

    /** pomera nerešeno plaćanje na kraj reda, da jedna grupa ne blokira ostala */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE PayPalPayment p SET p.updatedAt = :now, p.version = p.version + 1 WHERE p.id = :id")
    int touch(@Param("id") Long id, @Param("now") Instant now);
}
