package com.example.parking_backend.session;

import org.springframework.data.jpa.repository.JpaRepository;

public interface SessionStatusHistoryRepository extends JpaRepository<SessionStatusHistory, Long> {
}
