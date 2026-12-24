package com.example.acquirer_bank.repository;

import com.example.acquirer_bank.model.Card;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface CardRepository extends JpaRepository<Card, Long> {

    /** Pretraga po HMAC-u PAN-a (vidi PanHasher); pun PAN se nikad ne šalje u upit. */
    Optional<Card> findByPanHmac(String panHmac);
}
