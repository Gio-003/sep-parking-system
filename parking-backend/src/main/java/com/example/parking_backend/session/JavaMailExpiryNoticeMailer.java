package com.example.parking_backend.session;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

@Component
public class JavaMailExpiryNoticeMailer implements ExpiryNoticeMailer {

    private final JavaMailSender mail;
    private final String from;

    public JavaMailExpiryNoticeMailer(JavaMailSender mail,
                                      @Value("${parking.mail.from:parking@localhost}") String from) {
        this.mail = mail;
        this.from = from;
    }

    @Override
    public void send(String to, String subject, String body) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(to);
        message.setSubject(subject);
        message.setText(body);
        mail.send(message);
    }
}
