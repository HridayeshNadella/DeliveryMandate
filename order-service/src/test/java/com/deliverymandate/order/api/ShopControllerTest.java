package com.deliverymandate.order.api;

import com.deliverymandate.order.PostgresTestSupport;
import com.deliverymandate.order.TestShop;
import com.deliverymandate.order.client.ProductClient;
import com.deliverymandate.order.outbox.OutboxPoller;
import com.deliverymandate.order.service.OrderService;
import com.deliverymandate.order.service.WalletService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class ShopControllerTest {

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        PostgresTestSupport.register(r);
        r.add("app.orders.release-interval-ms", () -> "3600000");
    }

    @MockBean OutboxPoller poller;
    @MockBean ProductClient products;
    @Autowired MockMvc mvc;
    @Autowired OrderService orders;
    @Autowired WalletService wallet;
    @Autowired JdbcTemplate jdbc;

    private UUID acceptedOrderFor(UUID shop, UUID owner) {
        UUID customer = UUID.randomUUID(), product = UUID.randomUUID();
        wallet.credit(customer.toString(), new BigDecimal("100"));
        when(products.lookup(any())).thenReturn(Map.of(product, TestShop.info("10.00", shop, owner, true)));
        UUID id = orders.placeOrder(customer, new CreateOrderRequest(List.of(new CreateOrderRequest.Item(product, 1)), null, "7")).getId();
        orders.applyInventoryResult(id, true);
        jdbc.update("update orders set created_at = now() - interval '10 minutes' where id = ?", id);
        orders.release(id);
        return id;
    }

    @Test
    void ownerRoutesNeedTheOwnerRole() throws Exception {
        mvc.perform(get("/owner/orders")).andExpect(status().isForbidden());
        mvc.perform(get("/owner/orders").header("X-User-Id", UUID.randomUUID()).header("X-User-Role", "USER")).andExpect(status().isForbidden());
        mvc.perform(get("/owner/orders").header("X-User-Id", UUID.randomUUID()).header("X-User-Role", "ADMIN")).andExpect(status().isForbidden());
        mvc.perform(get("/owner/wallet").header("X-User-Id", UUID.randomUUID()).header("X-User-Role", "USER")).andExpect(status().isForbidden());
    }

    @Test
    void anOwnerSeesOnlyTheirOwnShopsOrdersWithTheSeatAndNeverTheOtp() throws Exception {
        UUID ownerA = UUID.randomUUID(), ownerB = UUID.randomUUID();
        UUID a = acceptedOrderFor(UUID.randomUUID(), ownerA);
        UUID b = acceptedOrderFor(UUID.randomUUID(), ownerB);

        mvc.perform(get("/owner/orders").header("X-User-Id", ownerA).header("X-User-Role", "OWNER"))
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].id").value(a.toString()))
                .andExpect(jsonPath("$[0].seat").value("7")).andExpect(jsonPath("$[0].pickupCode").doesNotExist());
        mvc.perform(get("/owner/orders").header("X-User-Id", ownerB).header("X-User-Role", "OWNER"))
                .andExpect(jsonPath("$[0].id").value(b.toString()));
        mvc.perform(get("/owner/wallet").header("X-User-Id", ownerA).header("X-User-Role", "OWNER")).andExpect(jsonPath("$.balance").value(10.0));

        mvc.perform(post("/owner/orders/" + b + "/ready").header("X-User-Id", ownerA).header("X-User-Role", "OWNER")).andExpect(status().isNotFound());
        mvc.perform(post("/owner/orders/" + a + "/ready").header("X-User-Id", ownerA).header("X-User-Role", "OWNER")).andExpect(status().isNoContent());
        mvc.perform(post("/owner/orders/" + a + "/serve").header("X-User-Id", ownerB).header("X-User-Role", "OWNER")
                .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"000000\"}")).andExpect(status().isNotFound());
    }

    @Test
    void adminSeesEarningsPerShopButNobodyElseDoes() throws Exception {
        UUID shop = UUID.randomUUID();
        acceptedOrderFor(shop, UUID.randomUUID());
        mvc.perform(get("/admin/earnings").header("X-User-Role", "OWNER")).andExpect(status().isForbidden());
        mvc.perform(get("/admin/earnings").header("X-User-Role", "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.shops[?(@.shopId=='" + shop + "')].orders").value(1))
                .andExpect(jsonPath("$.shops[?(@.shopId=='" + shop + "')].sales").value(10.0))
                .andExpect(jsonPath("$.shops[?(@.shopId=='" + shop + "')].fees").value(0.1));
    }
}
