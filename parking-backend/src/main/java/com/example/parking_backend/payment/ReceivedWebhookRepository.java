package com.example.parking_backend.payment;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ReceivedWebhookRepository extends JpaRepository<ReceivedWebhook, Long> {

    boolean existsByEventId(String eventId);
}
