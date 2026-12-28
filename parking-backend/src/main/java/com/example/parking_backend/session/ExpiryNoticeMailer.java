package com.example.parking_backend.session;

/** Slanje jednog obaveštenja. Test zamene može da zaustavi SMTP usred slanja. */
public interface ExpiryNoticeMailer {

    void send(String to, String subject, String body);
}
