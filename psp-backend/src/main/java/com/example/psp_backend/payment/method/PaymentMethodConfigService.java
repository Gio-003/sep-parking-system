package com.example.psp_backend.payment.method;

import com.example.psp_backend.common.exception.BusinessException;
import com.example.psp_backend.model.Client;
import com.example.psp_backend.model.ClientPaymentMethod;
import com.example.psp_backend.repository.ClientPaymentMethodRepository;
import com.example.psp_backend.repository.ClientRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.util.Optional;

/**
 * Podešavanja načina plaćanja po klijentu ({@code ClientPaymentMethod.configJson}). Za sada samo
 * CARD; menja ih super admin. Bez podešavanja se CARD ne nudi u checkout-u.
 */
@Service
public class PaymentMethodConfigService {

    public static final String CARD = "CARD";
    private static final Logger log = LoggerFactory.getLogger(PaymentMethodConfigService.class);

    private final ClientRepository clients;
    private final ClientPaymentMethodRepository clientMethods;
    private final JsonMapper json;

    public PaymentMethodConfigService(ClientRepository clients, ClientPaymentMethodRepository clientMethods,
                                      JsonMapper json) {
        this.clients = clients;
        this.clientMethods = clientMethods;
        this.json = json;
    }

    @Transactional
    public CardMethodConfig setCardConfig(String merchantId, CardMethodConfig config) {
        ClientPaymentMethod cpm = cardSubscription(merchantId);
        cpm.setConfigJson(json.writeValueAsString(config));
        log.info("CARD podešavanja promenjena (merchantId={}, acquirerMerchantId={})",
                merchantId, config.acquirerMerchantId());
        return config;
    }

    @Transactional(readOnly = true)
    public CardMethodConfig getCardConfig(String merchantId) {
        return parseCard(cardSubscription(merchantId).getConfigJson())
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "CARD podešavanja nisu uneta"));
    }

    /** CARD podešavanja klijenta, ako je pretplaćen i podešavanja su uneta i ispravna (za checkout) */
    @Transactional(readOnly = true)
    public Optional<CardMethodConfig> findCardConfig(Long clientId) {
        return clientMethods.findByClientIdAndPaymentMethodCode(clientId, CARD)
                .flatMap(cpm -> parseCard(cpm.getConfigJson()));
    }

    private ClientPaymentMethod cardSubscription(String merchantId) {
        Client client = clients.findByMerchantId(merchantId);
        if (client == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "Klijent ne postoji");
        }
        return clientMethods.findByClientIdAndPaymentMethodCode(client.getId(), CARD)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "Klijent nije pretplaćen na CARD"));
    }

    private Optional<CardMethodConfig> parseCard(String configJson) {
        if (configJson == null || configJson.isBlank()) {
            return Optional.empty();
        }
        try {
            CardMethodConfig config = json.readValue(configJson, CardMethodConfig.class);
            return config.acquirerMerchantId() == null || config.acquirerMerchantId().isBlank()
                    ? Optional.empty() : Optional.of(config);
        } catch (JacksonException e) {
            log.warn("Neispravan CARD configJson u bazi, zanemaren");
            return Optional.empty();
        }
    }
}
