package com.example.psp_backend.payment.plugin;

import com.example.psp_backend.repository.PaymentMethodRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;

/**
 * Upisuje {@code PaymentMethod.pluginUrl} iz {@code psp.plugins.<kod>.url}. Radi na
 * ApplicationReadyEvent, dakle posle PaymentMethodSeeder-a (CommandLineRunner), pa seeder
 * ne mora da se menja. Konfiguracija je izvor istine: promenjen URL se upisuje pri sledećem startu.
 */
@Component
@RequiredArgsConstructor
public class PluginUrlSynchronizer {

    private static final Logger log = LoggerFactory.getLogger(PluginUrlSynchronizer.class);

    private final PspPluginProperties properties;
    private final PaymentMethodRepository paymentMethods;

    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void synchronize() {
        properties.plugins().forEach((code, plugin) -> paymentMethods.findByCode(code).ifPresentOrElse(
                method -> {
                    if (!Objects.equals(method.getPluginUrl(), plugin.url())) {
                        method.setPluginUrl(plugin.url());
                        paymentMethods.save(method);
                        log.info("Plugin za {}: {}", code, plugin.url());
                    }
                },
                () -> log.warn("psp.plugins.{} je podešen, ali metoda {} ne postoji", code.toLowerCase(), code)));
    }
}
