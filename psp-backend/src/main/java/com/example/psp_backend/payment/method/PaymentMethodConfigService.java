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
import java.util.Set;

/**
 * Podešavanja načina plaćanja po klijentu ({@code ClientPaymentMethod.configJson}) za metode
 * preko acquirer banke: CARD i QR (bankin MERCHANT_ID prodavca). Menja ih super admin. Bez
 * podešavanja se metoda ne nudi u checkout-u.
 */
@Service
public class PaymentMethodConfigService {

    public static final String CARD = "CARD";
    public static final String QR = "QR";
    /** metode kojima plugin traži {@code config.acquirerMerchantId} */
    public static final Set<String> ACQUIRER_METHODS = Set.of(CARD, QR);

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
    public AcquirerMethodConfig setConfig(String merchantId, String code, AcquirerMethodConfig config) {
        ClientPaymentMethod cpm = subscription(merchantId, code);
        cpm.setConfigJson(json.writeValueAsString(config));
        log.info("{} podešavanja promenjena (merchantId={}, acquirerMerchantId={})",
                code, merchantId, config.acquirerMerchantId());
        return config;
    }

    @Transactional(readOnly = true)
    public AcquirerMethodConfig getConfig(String merchantId, String code) {
        return parse(subscription(merchantId, code).getConfigJson())
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, code + " podešavanja nisu uneta"));
    }

    /** Podešavanja metode klijenta, ako je pretplaćen i podešavanja su uneta i ispravna (za checkout) */
    @Transactional(readOnly = true)
    public Optional<AcquirerMethodConfig> findConfig(Long clientId, String code) {
        return clientMethods.findByClientIdAndPaymentMethodCode(clientId, code)
                .flatMap(cpm -> parse(cpm.getConfigJson()));
    }

    private ClientPaymentMethod subscription(String merchantId, String code) {
        if (!ACQUIRER_METHODS.contains(code)) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "Metoda " + code + " nema podešavanja banke");
        }
        Client client = clients.findByMerchantId(merchantId);
        if (client == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "Klijent ne postoji");
        }
        return clientMethods.findByClientIdAndPaymentMethodCode(client.getId(), code)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "Klijent nije pretplaćen na " + code));
    }

    private Optional<AcquirerMethodConfig> parse(String configJson) {
        if (configJson == null || configJson.isBlank()) {
            return Optional.empty();
        }
        try {
            AcquirerMethodConfig config = json.readValue(configJson, AcquirerMethodConfig.class);
            return config.acquirerMerchantId() == null || config.acquirerMerchantId().isBlank()
                    ? Optional.empty() : Optional.of(config);
        } catch (JacksonException e) {
            log.warn("Neispravan configJson u bazi, zanemaren");
            return Optional.empty();
        }
    }
}
