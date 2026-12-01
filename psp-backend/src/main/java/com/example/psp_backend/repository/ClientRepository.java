package com.example.psp_backend.repository;

import com.example.psp_backend.model.Client;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface ClientRepository extends JpaRepository<Client, Long> {
    Client findByMerchantId(String merchantId);
    boolean existsByMerchantId(String merchantId);
    Optional<Client> findById(String username);
}