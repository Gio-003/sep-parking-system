package com.example.card_plugin.security;

import com.example.card_plugin.support.MutableClock;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class InternalTokenFilterTest {

    private static final String TOKEN = "unit-test-internal-token-0123456789abcdef";

    private final InternalTokenFilter filter = new InternalTokenFilter(TOKEN, new MutableClock());

    @Test
    void propustaIspravanToken() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/card/api/payments");
        request.addHeader(InternalTokenFilter.HEADER, TOKEN);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(chain.getRequest()).isSameAs(request);
        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void odbijaZahtevBezTokena() throws Exception {
        assertRejected(null);
    }

    @Test
    void odbijaPogresanToken() throws Exception {
        assertRejected(TOKEN + "x");
        assertRejected(TOKEN.substring(1));
        assertRejected("");
    }

    private void assertRejected(String token) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/card/api/payments");
        if (token != null) {
            request.addHeader(InternalTokenFilter.HEADER, token);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(chain.getRequest()).as("lanac ne sme da se nastavi").isNull();
        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentType()).startsWith("application/json");
        String body = response.getContentAsString();
        assertThat(body).contains("\"status\":401", "\"message\":\"Neispravan ili nedostaje X-Internal-Token\"");
        assertThat(body).doesNotContain(TOKEN);
        if (token != null && !token.isEmpty()) {
            assertThat(body).doesNotContain(token);
        }
    }
}
