package com.example.psp_backend.payment.merchant;

import com.example.psp_backend.payment.security.ApiKeyAuthenticationFilter;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/**
 * Swagger za /api/v1/**: umesto JWT-a dashboard-a (globalni bearerAuth iz OpenApiConfig-a)
 * traže se zaglavlja X-Merchant-Id i X-Api-Key, oba u istom zahtevu.
 */
@Configuration
class MerchantApiDocs {

    static final String MERCHANT_ID_SCHEME = "merchantId";
    static final String API_KEY_SCHEME = "merchantApiKey";

    @Bean
    OpenApiCustomizer merchantApiKeyCustomizer() {
        return openApi -> {
            if (openApi.getComponents() == null) {
                openApi.setComponents(new Components());
            }
            openApi.getComponents()
                    .addSecuritySchemes(MERCHANT_ID_SCHEME, header(ApiKeyAuthenticationFilter.MERCHANT_ID_HEADER))
                    .addSecuritySchemes(API_KEY_SCHEME, header(ApiKeyAuthenticationFilter.API_KEY_HEADER));
            if (openApi.getPaths() == null) {
                return;
            }
            SecurityRequirement both = new SecurityRequirement().addList(MERCHANT_ID_SCHEME).addList(API_KEY_SCHEME);
            openApi.getPaths().forEach((path, item) -> {
                if (path.startsWith("/api/v1/")) {
                    item.readOperations().forEach(op -> op.setSecurity(List.of(both)));
                }
            });
        };
    }

    private static SecurityScheme header(String name) {
        return new SecurityScheme().type(SecurityScheme.Type.APIKEY).in(SecurityScheme.In.HEADER).name(name);
    }
}
