package com.example.acquirer_bank.repository;

import com.example.acquirer_bank.model.BankUser;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface BankUserRepository extends JpaRepository<BankUser, Long> {

    @EntityGraph(attributePaths = "account")
    Optional<BankUser> findByUsername(String username);

    @EntityGraph(attributePaths = "account")
    Optional<BankUser> findWithAccountById(Long id);
}
