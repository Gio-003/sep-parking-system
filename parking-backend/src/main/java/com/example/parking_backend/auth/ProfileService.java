package com.example.parking_backend.auth;

import com.example.parking_backend.common.ParkingException;
import com.example.parking_backend.session.NoticeStatus;
import com.example.parking_backend.session.SessionExpiryNotice;
import com.example.parking_backend.session.SessionExpiryNoticeRepository;
import com.example.parking_backend.user.AppUser;
import com.example.parking_backend.user.AppUserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;

/**
 * Profil korisnika: {@code notifyBeforeMinutes}. Izmena preračunava {@code scheduledAt} samo za
 * PENDING obaveštenja tog korisnika. SENT i CANCELLED se ne diraju.
 */
@Service
public class ProfileService {

    private final AppUserRepository users;
    private final SessionExpiryNoticeRepository notices;

    public ProfileService(AppUserRepository users, SessionExpiryNoticeRepository notices) {
        this.users = users;
        this.notices = notices;
    }

    @Transactional(readOnly = true)
    public UserView get(Long userId) {
        return UserView.from(user(userId));
    }

    @Transactional
    public UserView update(Long userId, int notifyBeforeMinutes) {
        AppUser user = user(userId);
        user.setNotifyBeforeMinutes(notifyBeforeMinutes);
        Duration before = Duration.ofMinutes(notifyBeforeMinutes);
        for (SessionExpiryNotice notice : notices.findByUserIdAndStatus(userId, NoticeStatus.PENDING)) {
            notice.setScheduledAt(notice.getEndAt().minus(before));
        }
        return UserView.from(user);
    }

    private AppUser user(Long userId) {
        return users.findById(userId)
                .orElseThrow(() -> new ParkingException(HttpStatus.UNAUTHORIZED, "Prijava je istekla"));
    }
}
