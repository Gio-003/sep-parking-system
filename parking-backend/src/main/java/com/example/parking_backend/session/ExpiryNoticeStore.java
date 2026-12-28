package com.example.parking_backend.session;

import com.example.parking_backend.config.NoticeProperties;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Preuzimanje obaveštenja (zakup) i upis ishoda. Svaka metoda je kratka DB transakcija; SMTP je van nje.
 */
@Component
public class ExpiryNoticeStore {

    private final SessionExpiryNoticeRepository notices;
    private final NoticeProperties properties;

    public ExpiryNoticeStore(SessionExpiryNoticeRepository notices, NoticeProperties properties) {
        this.notices = notices;
        this.properties = properties;
    }

    @Transactional
    public int cancelExpired(Instant now) {
        return notices.cancelExpired(now);
    }

    /**
     * Preuzima do {@code batchSize} dospelih PENDING redova za ovu instancu. Zakup važi i posle
     * commit-a, pa ih druga instanca ne preuzima dok ne istekne.
     */
    @Transactional
    public List<Long> claim(String instanceId, Instant now) {
        List<SessionExpiryNotice> due = notices.lockDue(now, PageRequest.of(0, properties.batchSize()));
        List<Long> ids = new ArrayList<>(due.size());
        Instant until = now.plus(properties.lease());
        for (SessionExpiryNotice n : due) {
            n.setLockedUntil(until);
            n.setLockedBy(instanceId);
            ids.add(n.getId());
        }
        return ids;
    }

    @Transactional(readOnly = true)
    public SessionExpiryNotice load(Long id) {
        return notices.findWithDetailsById(id).orElse(null);
    }

    /** SENT samo ako red i dalje drži ova instanca i još je PENDING. */
    @Transactional
    public boolean markSent(Long id, String instanceId, Instant now) {
        return notices.markSent(id, instanceId, now) == 1;
    }

    @Transactional
    public boolean cancelOwned(Long id, String instanceId) {
        return notices.cancelOwned(id, instanceId) == 1;
    }

    @Transactional
    public void releaseOwned(Long id, String instanceId) {
        notices.releaseOwned(id, instanceId);
    }
}
