package com.example.parking_backend.zone;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ParkingZoneRepository extends JpaRepository<ParkingZone, Long> {

    @EntityGraph(attributePaths = "priceRules")
    List<ParkingZone> findByActiveTrueOrderByCodeAsc();

    @EntityGraph(attributePaths = "priceRules")
    Optional<ParkingZone> findWithRulesById(Long id);

    boolean existsByCode(String code);
}
