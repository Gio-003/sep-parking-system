package com.example.psp_backend.payment.checkout;

import com.example.psp_backend.model.Client;
import com.example.psp_backend.payment.support.PaymentFixture;
import com.example.psp_backend.payment.support.PluginWireMock;
import com.example.psp_backend.payment.transaction.PspTransaction;
import com.example.psp_backend.payment.transaction.TransactionStatus;
import com.example.psp_backend.repository.ClientRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** (c) GET /checkout/{id}/return: preusmerenje prema statusu iz baze PSP-a. */
@SpringBootTest
@AutoConfigureMockMvc
class CheckoutReturnTest {

    @DynamicPropertySource
    static void plugin(DynamicPropertyRegistry registry) {
        PluginWireMock.register(registry);
    }

    @Autowired
    private MockMvc mvc;
    @Autowired
    private PaymentFixture fixture;
    @Autowired
    private ClientRepository clients;

    private Client parking;

    @BeforeEach
    void setUp() {
        parking = fixture.parking();
    }

    @AfterEach
    void tearDown() {
        fixture.cleanUp();
    }

    private ResultActions back(Object id) throws Exception {
        return mvc.perform(get("/checkout/{id}/return", id));
    }

    private PspTransaction withStatus(String orderId, TransactionStatus status) {
        PspTransaction t = fixture.redirected(parking, orderId);
        t.setStatus(status);
        return fixture.save(t);
    }

    @Test
    void zavrsniStatusVodiNaOdgovarajuciUrlProdavca() throws Exception {
        String[][] cases = {
                {"SUCCESS", "http://merchant.test/success?merchantOrderId=ORD-S"},
                {"FAILED", "http://merchant.test/failed?merchantOrderId=ORD-F"},
                {"EXPIRED", "http://merchant.test/failed?merchantOrderId=ORD-E"},
                {"ERROR", "http://merchant.test/error?merchantOrderId=ORD-X"}};
        String[] orders = {"ORD-S", "ORD-F", "ORD-E", "ORD-X"};
        for (int i = 0; i < cases.length; i++) {
            PspTransaction t = withStatus(orders[i], TransactionStatus.valueOf(cases[i][0]));
            back(t.getPspTransactionId())
                    .andExpect(status().isFound())
                    .andExpect(header().string("Location", cases[i][1]))
                    .andExpect(header().string("Cache-Control", "no-store"));
        }
    }

    @Test
    void ishodJosNepoznatVodiNaSuccessSaPending() throws Exception {
        PspTransaction redirected = fixture.redirected(parking, "ORD-R");
        back(redirected.getPspTransactionId())
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "http://merchant.test/success?merchantOrderId=ORD-R&status=pending"));

        PspTransaction initiated = fixture.transaction(parking, "ORD-I");
        back(initiated.getPspTransactionId())
                .andExpect(header().string("Location", "http://merchant.test/success?merchantOrderId=ORD-I&status=pending"));
    }

    @Test
    void isteklaTransakcijaSeProglasavaPrePreusmerenja() throws Exception {
        PspTransaction t = fixture.transaction(parking, "ORD-1");
        fixture.expire(t);
        back(t.getPspTransactionId())
                .andExpect(header().string("Location", "http://merchant.test/failed?merchantOrderId=ORD-1"));
        assertThat(fixture.reload(t).getStatus()).isEqualTo(TransactionStatus.EXPIRED);
    }

    @Test
    void urlProdavcaSaUpitomDobijaDodatniParametar() throws Exception {
        parking.setSuccessUrl("https://parking.example/placanje/uspeh?lang=sr");
        clients.save(parking);
        PspTransaction t = withStatus("ORD-1", TransactionStatus.SUCCESS);
        back(t.getPspTransactionId())
                .andExpect(header().string("Location",
                        "https://parking.example/placanje/uspeh?lang=sr&merchantOrderId=ORD-1"));
    }

    @Test
    void nepoznataIliNeispravnaTransakcijaDajeHtml404() throws Exception {
        for (Object id : new Object[]{UUID.randomUUID(), "nije-uuid", "<script>"}) {
            back(id)
                    .andExpect(status().isNotFound())
                    .andExpect(header().doesNotExist("Location"))
                    .andExpect(content().contentTypeCompatibleWith("text/html"))
                    .andExpect(content().string(containsString("Plaćanje nije pronađeno")))
                    .andExpect(content().string(not(containsString("script"))));
        }
    }
}
