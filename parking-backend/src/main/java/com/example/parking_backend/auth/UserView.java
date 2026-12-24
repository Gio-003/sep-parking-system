package com.example.parking_backend.auth;

import com.example.parking_backend.user.AppUser;

public record UserView(Long id, String email, String fullName, int notifyBeforeMinutes) {

    public static UserView from(AppUser user) {
        return new UserView(user.getId(), user.getEmail(), user.getFullName(), user.getNotifyBeforeMinutes());
    }
}
