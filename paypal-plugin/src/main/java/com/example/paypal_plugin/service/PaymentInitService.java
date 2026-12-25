package com.example.paypal_plugin.service;

import com.example.paypal_plugin.config.PayPalProperties;
import com.example.paypal_plugin.dto.InitPaymentRequest;
import com.example.paypal_plugin.dto.InitPaymentResponse;
import com.example.paypal_plugin.exception.PayPalPluginException;
import com.example.paypal_plugin.model.CoreNotifyResult;
import com.example.paypal_plugin.model.PayPalPayment;
import com.example.paypal_plugin.model.PayPalPaymentStatus;
import com.example.paypal_plugin.repository.PayPalPaymentRepository;
import com.example.paypal_plugin.service.paypal.PayPalClient;
import com.example.paypal_plugin.service.paypal.PayPalException;
import com.example.paypal_plugin.service.paypal.PayPalOrder;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;

/**
 * Init je idempotentan po pspTransactionId. Red se commituje pre poziva PayPal-a, a ponovljen
 * poziv šalje isti PayPal-Request-Id, pa nastaje samo jedan order.
 */
@Slf4j
@Service
public class PaymentInitService {

    private final PayPalPaymentRepository repository;
    private final PayPalClient paypal;
    private final CurrencyConverter converter;
    private final PayPalProperties properties;
    private final Clock clock;

    public PaymentInitService(PayPalPaymentRepository repository, PayPalClient paypal, CurrencyConverter converter,
                              PayPalProperties properties, Clock clock) {
        this.repository = repository;
        this.paypal = paypal;
        this.converter = converter;
        this.properties = properties;
        this.clock = clock;
    }

    public record InitResult(InitPaymentResponse response, boolean created) {
    }

    public InitResult init(InitPaymentRequest request) {
        boolean created = false;
        PayPalPayment payment = repository.findByPspTransactionId(request.pspTransactionId()).orElse(null);
        if (payment == null) {
            try {
                payment = repository.saveAndFlush(newPayment(request));
                created = true;
            } catch (DataIntegrityViolationException e) {
                payment = repository.findByPspTransactionId(request.pspTransactionId()).orElseThrow(() -> e);
            }
        }
        if (!created && (payment.getAmount().compareTo(request.amount()) != 0
                || !payment.getCurrency().equals(request.currency())
                || !payment.getPspMerchantId().equals(request.pspMerchantId())
                || !Objects.equals(payment.getPayeeMerchantId(), payee(request)))) {
            throw new PayPalPluginException(HttpStatus.CONFLICT,
                    "Isti pspTransactionId je već poslat sa drugim podacima");
        }
        if (payment.getStatus().isFinal()) {
            throw new PayPalPluginException(HttpStatus.CONFLICT, "Plaćanje je već završeno");
        }
        if (payment.getOrderId() != null) {
            return new InitResult(InitPaymentResponse.from(payment), created);
        }

        PayPalOrder order;
        try {
            order = paypal.createOrder(payment);
        } catch (PayPalException e) {
            if (e.isRejection()) {
                int updated = repository.finish(payment.getId(), PayPalPaymentStatus.INITIATED,
                        PayPalPaymentStatus.ERROR, null, null, clock.instant());
                if (updated == 1) {
                    // Core ishod saznaje iz odgovora na init
                    repository.markCoreNotified(payment.getId(), CoreNotifyResult.INIT_RESPONSE, clock.instant());
                }
                log.warn("Init {}: PayPal je odbio order (HTTP {})", payment.getPspTransactionId(), e.status());
                throw new PayPalPluginException(HttpStatus.UNPROCESSABLE_CONTENT, "PayPal je odbio zahtev");
            }
            log.warn("Init {}: PayPal nije dostupan (HTTP {})", payment.getPspTransactionId(), e.status());
            throw new PayPalPluginException(HttpStatus.BAD_GATEWAY, "PayPal trenutno nije dostupan");
        }
        String url = order.approvalUrl();
        if (url == null) {
            throw new PayPalPluginException(HttpStatus.BAD_GATEWAY, "PayPal nije vratio adresu za odobravanje");
        }
        repository.markPending(payment.getId(), order.id(), url, clock.instant());
        PayPalPayment stored = repository.findById(payment.getId()).orElseThrow();
        return new InitResult(InitPaymentResponse.from(stored), created);
    }

    private PayPalPayment newPayment(InitPaymentRequest request) {
        CurrencyConverter.Converted converted = converter.convert(request.amount(), request.currency());
        Instant now = clock.instant();
        return PayPalPayment.builder()
                .pspTransactionId(request.pspTransactionId())
                .pspMerchantId(request.pspMerchantId())
                .payeeMerchantId(payee(request))
                .amount(request.amount())
                .currency(request.currency())
                .payAmount(converted.amount())
                .payCurrency(converted.currency())
                .exchangeRate(converted.rate())
                .expiresAt(now.plus(properties.paymentTtl()))
                .createdAt(now)
                .updatedAt(now)
                .build();
    }

    private static String payee(InitPaymentRequest request) {
        String id = request.config() == null ? null : request.config().paypalMerchantId();
        return id == null || id.isBlank() ? null : id;
    }
}
