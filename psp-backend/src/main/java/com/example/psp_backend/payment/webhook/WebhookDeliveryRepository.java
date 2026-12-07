package com.example.psp_backend.payment.webhook;

import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

public interface WebhookDeliveryRepository extends JpaRepository<WebhookDelivery, Long> {

    /**
     * Isporuke spremne za slanje, zaključane sa SELECT … FOR UPDATE SKIP LOCKED (lock timeout -2
     * je Hibernate-ov SKIP_LOCKED): redove koje u istom trenutku preuzima druga instanca ova
     * preskače umesto da čeka. Klijenti iz {@code busy} (popunjen limit) se ne preuzimaju.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    @Query("""
            select d from WebhookDelivery d
            where d.status = com.example.psp_backend.payment.webhook.WebhookDeliveryStatus.PENDING
              and d.nextAttemptAt <= :now
              and (d.lockedUntil is null or d.lockedUntil < :now)
              and d.client.id not in :busy
            order by d.nextAttemptAt, d.id""")
    List<WebhookDelivery> lockDue(@Param("now") Instant now, @Param("busy") Collection<Long> busyClientIds,
                                  Pageable page);

    List<WebhookDelivery> findByTransactionId(Long transactionId);
}
