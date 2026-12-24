package com.example.psp_backend.payment.checkout;

import com.example.psp_backend.model.ClientPaymentMethod;
import com.example.psp_backend.model.PaymentMethod;
import com.example.psp_backend.payment.method.AcquirerMethodConfig;
import com.example.psp_backend.payment.method.PaymentMethodConfigService;
import com.example.psp_backend.payment.plugin.PluginClient;
import com.example.psp_backend.repository.ClientPaymentMethodRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Načini plaćanja koje kupac sme da izabere za transakciju prodavca: prodavac ga ima aktivnog,
 * metoda je dostupna u katalogu, plugin je podešen (URL i token), a podešavanja metode su
 * uneta (za CARD i QR {@code acquirerMerchantId}). {@code config} ide plugin-u u init-u.
 */
@Component
public class OfferedMethods {

    public record Offered(String code, String name, Object config) {
    }

    private final ClientPaymentMethodRepository clientMethods;
    private final PaymentMethodConfigService configs;
    private final PluginClient plugins;
    private final JsonMapper json;

    public OfferedMethods(ClientPaymentMethodRepository clientMethods, PaymentMethodConfigService configs,
                          PluginClient plugins, JsonMapper json) {
        this.clientMethods = clientMethods;
        this.configs = configs;
        this.plugins = plugins;
        this.json = json;
    }

    @Transactional(readOnly = true)
    public List<Offered> forClient(Long clientId) {
        return clientMethods.findByClientId(clientId).stream()
                .filter(ClientPaymentMethod::isActive)
                .filter(cpm -> cpm.getPaymentMethod().isAvailable())
                .filter(cpm -> plugins.isConfigured(cpm.getPaymentMethod().getCode()))
                .flatMap(cpm -> config(clientId, cpm).stream().map(config -> {
                    PaymentMethod pm = cpm.getPaymentMethod();
                    return new Offered(pm.getCode(), pm.getName(), config);
                }))
                .sorted(Comparator.comparing(Offered::code))
                .toList();
    }

    public Optional<Offered> find(Long clientId, String code) {
        return forClient(clientId).stream().filter(o -> o.code().equals(code)).findFirst();
    }

    private Optional<Object> config(Long clientId, ClientPaymentMethod cpm) {
        String code = cpm.getPaymentMethod().getCode();
        if (PaymentMethodConfigService.ACQUIRER_METHODS.contains(code)) {
            return configs.findConfig(clientId, code).map(AcquirerMethodConfig.class::cast);
        }
        // ostale metode (kad dobiju plugin): configJson kakav jeste, ili prazan objekat
        String raw = cpm.getConfigJson();
        if (raw == null || raw.isBlank()) {
            return Optional.of(Map.of());
        }
        try {
            JsonNode node = json.readTree(raw);
            return node.isObject() ? Optional.of(node) : Optional.empty();
        } catch (JacksonException e) {
            return Optional.empty();
        }
    }
}
