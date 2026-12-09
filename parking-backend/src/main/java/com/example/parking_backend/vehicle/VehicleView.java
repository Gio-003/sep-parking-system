package com.example.parking_backend.vehicle;

public record VehicleView(Long id, String registration, String displayRegistration, String label) {

    public static VehicleView from(Vehicle v) {
        return new VehicleView(v.getId(), v.getRegistration(), Registrations.display(v.getRegistration()),
                v.getLabel());
    }
}
