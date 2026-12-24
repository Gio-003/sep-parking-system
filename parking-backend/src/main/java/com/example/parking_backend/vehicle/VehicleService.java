package com.example.parking_backend.vehicle;

import com.example.parking_backend.common.ParkingException;
import com.example.parking_backend.session.ParkingSessionRepository;
import com.example.parking_backend.user.AppUserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;

/** Vozila korisnika. Korisnik vidi i menja samo svoja vozila (tuđe vozilo je 404). */
@Service
public class VehicleService {

    private final VehicleRepository vehicles;
    private final AppUserRepository users;
    private final ParkingSessionRepository sessions;
    private final Clock clock;

    public VehicleService(VehicleRepository vehicles, AppUserRepository users, ParkingSessionRepository sessions,
                          Clock clock) {
        this.vehicles = vehicles;
        this.users = users;
        this.sessions = sessions;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<VehicleView> list(Long userId) {
        return vehicles.findByOwnerIdAndActiveTrueOrderByCreatedAtAsc(userId).stream().map(VehicleView::from).toList();
    }

    /** Dodaje vozilo; ranije uklonjeno vozilo sa istom oznakom se ponovo aktivira. */
    @Transactional
    public VehicleView add(Long userId, VehicleRequest request) {
        String registration = Registrations.normalize(request.registration());
        if (!Registrations.isValid(registration)) {
            throw ParkingException.badRequest("Registarska oznaka sme da sadrži samo slova i cifre (2–10 znakova)");
        }
        String label = request.label() == null || request.label().isBlank() ? null : request.label().trim();
        Vehicle existing = vehicles.findByOwnerIdAndRegistration(userId, registration).orElse(null);
        if (existing != null && existing.isActive()) {
            throw ParkingException.conflict("Vozilo sa ovom oznakom je već uneto");
        }
        if (existing != null) {
            existing.setActive(true);
            existing.setLabel(label);
            return VehicleView.from(existing);
        }
        Vehicle vehicle = Vehicle.builder()
                .owner(users.getReferenceById(userId))
                .registration(registration)
                .label(label)
                .createdAt(clock.instant())
                .build();
        return VehicleView.from(vehicles.save(vehicle));
    }

    /** Uklanja vozilo iz liste; istorija ostaje. Vozilo sa sesijom koja traje se ne uklanja. */
    @Transactional
    public void remove(Long userId, Long vehicleId) {
        Vehicle vehicle = vehicles.findByIdAndOwnerId(vehicleId, userId)
                .filter(Vehicle::isActive)
                .orElseThrow(() -> ParkingException.notFound("Vozilo ne postoji"));
        if (!sessions.findRunningForVehicle(vehicleId, clock.instant()).isEmpty()) {
            throw ParkingException.conflict("Vozilo ima aktivnu parking sesiju");
        }
        vehicle.setActive(false);
    }
}
