package com.example.parking_backend.vehicle;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface VehicleRepository extends JpaRepository<Vehicle, Long> {

    List<Vehicle> findByOwnerIdAndActiveTrueOrderByCreatedAtAsc(Long ownerId);

    Optional<Vehicle> findByOwnerIdAndRegistration(Long ownerId, String registration);

    Optional<Vehicle> findByIdAndOwnerId(Long id, Long ownerId);

    /**
     * Zaključava vozilo do kraja DB transakcije. Aktivacija sesije ga zaključava, pa dve
     * istovremene uplate za isto vozilo ne mogu obe da naprave aktivnu sesiju.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT v FROM Vehicle v WHERE v.id = :id")
    Optional<Vehicle> findForUpdate(@Param("id") Long id);
}
