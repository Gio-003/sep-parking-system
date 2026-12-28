package com.example.parking_backend.session;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SessionStatusHistoryRepository extends JpaRepository<SessionStatusHistory, Long> {

    @EntityGraph(attributePaths = "extension")
    List<SessionStatusHistory> findBySessionIdOrderByIdAsc(Long sessionId);
}
