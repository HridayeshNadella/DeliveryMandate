package com.deliverymandate.order.api;

import com.deliverymandate.order.PostgresTestSupport;
import com.deliverymandate.order.client.ProductClient;
import com.deliverymandate.order.outbox.OutboxPoller;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class OrderControllerTest {

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        PostgresTestSupport.register(r);
        r.add("app.orders.release-interval-ms", () -> "3600000");
    }

    @Autowired com.deliverymandate.order.service.WalletService wallet;

    @MockBean OutboxPoller poller;
    @MockBean ProductClient products;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;

    private final UUID product = UUID.randomUUID();

    private String body(int qty) {
        return "{\"items\":[{\"productId\":\"" + product + "\",\"quantity\":" + qty + "}]}";
    }

    private String placeAs(UUID user) throws Exception {
        wallet.credit(user.toString(), new BigDecimal("100"));
        when(products.lookup(any())).thenReturn(Map.of(product, com.deliverymandate.order.TestShop.info("4.00")));
        String json = mvc.perform(post("/orders").header("X-User-Id", user).contentType(MediaType.APPLICATION_JSON).content(body(2)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.totalAmount").value(8.0))
                .andExpect(jsonPath("$.customerId").value(user.toString()))
                .andReturn().getResponse().getContentAsString();
        return mapper.readTree(json).get("id").asText();
    }

    @Test
    void missingIdentityIs401() throws Exception {
        mvc.perform(post("/orders").contentType(MediaType.APPLICATION_JSON).content(body(1))).andExpect(status().isUnauthorized());
        mvc.perform(get("/orders")).andExpect(status().isUnauthorized());
    }

    @Test
    void clientCannotChooseItsOwnPriceOrCustomer() throws Exception {
        UUID user = UUID.randomUUID();
        wallet.credit(user.toString(), new BigDecimal("100"));
        when(products.lookup(any())).thenReturn(Map.of(product, com.deliverymandate.order.TestShop.info("4.00")));
        String sneaky = "{\"customerId\":\"" + UUID.randomUUID() + "\",\"items\":[{\"productId\":\"" + product
                + "\",\"quantity\":1,\"unitPrice\":0.01}]}";
        mvc.perform(post("/orders").header("X-User-Id", user).contentType(MediaType.APPLICATION_JSON).content(sneaky))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.customerId").value(user.toString()))
                .andExpect(jsonPath("$.totalAmount").value(4.0));
    }

    @Test
    void ownerCanReadListAndCancelButStrangersGet404() throws Exception {
        UUID owner = UUID.randomUUID(), stranger = UUID.randomUUID();
        String id = placeAs(owner);

        mvc.perform(get("/orders/" + id).header("X-User-Id", owner)).andExpect(status().isOk());
        mvc.perform(get("/orders").header("X-User-Id", owner)).andExpect(jsonPath("$[0].id").value(id));
        mvc.perform(get("/orders/" + id).header("X-User-Id", stranger)).andExpect(status().isNotFound());
        mvc.perform(get("/orders").header("X-User-Id", stranger)).andExpect(jsonPath("$").isEmpty());
        mvc.perform(post("/orders/" + id + "/cancel").header("X-User-Id", stranger)).andExpect(status().isNotFound());
        mvc.perform(get("/orders/" + id).header("X-User-Id", stranger).header("X-User-Role", "ADMIN")).andExpect(status().isOk());

        mvc.perform(post("/orders/" + id + "/cancel").header("X-User-Id", owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        mvc.perform(post("/orders/" + id + "/cancel").header("X-User-Id", owner)).andExpect(status().isOk());
    }

    @Test
    void validationAndDownstreamErrorsMapToProperStatuses() throws Exception {
        UUID user = UUID.randomUUID();
        mvc.perform(post("/orders").header("X-User-Id", user).contentType(MediaType.APPLICATION_JSON).content("{\"items\":[]}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/orders").header("X-User-Id", user).contentType(MediaType.APPLICATION_JSON).content(body(0)))
                .andExpect(status().isBadRequest());

        when(products.lookup(any())).thenReturn(Map.of());
        mvc.perform(post("/orders").header("X-User-Id", user).contentType(MediaType.APPLICATION_JSON).content(body(1)))
                .andExpect(status().isUnprocessableEntity());

        when(products.lookup(any())).thenThrow(new com.deliverymandate.order.service.ProductServiceUnavailableException("x", null));
        mvc.perform(post("/orders").header("X-User-Id", user).contentType(MediaType.APPLICATION_JSON).content(body(1)))
                .andExpect(status().isServiceUnavailable());
    }
}
