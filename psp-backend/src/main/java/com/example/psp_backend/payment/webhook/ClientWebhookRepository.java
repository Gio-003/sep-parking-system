package com.example.psp_backend.payment.webhook;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ClientWebhookRepository extends JpaRepository<ClientWebhook, Long> {

    Optional<ClientWebhook> findByClientId(Long clientId);
}
