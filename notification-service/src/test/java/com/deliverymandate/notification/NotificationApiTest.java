package com.deliverymandate.notification;

import com.deliverymandate.notification.domain.NotificationRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class NotificationApiTest {

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        PostgresTestSupport.register(r);
    }

    @Autowired MockMvc mvc;
    @Autowired NotificationRepository repository;

    @Test
    @org.springframework.transaction.annotation.Transactional
    void usersSeeOnlyTheirOwnAdminCanSeeOthersAndAnonymousIs401() throws Exception {
        UUID alice = UUID.randomUUID(), bob = UUID.randomUUID(), order = UUID.randomUUID();
        repository.insertIfAbsent(UUID.randomUUID(), UUID.randomUUID(), order, alice, "InventoryUpdated", "hi alice");
        repository.insertIfAbsent(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), bob, "OutOfStock", "hi bob");

        mvc.perform(get("/notifications").header("X-User-Id", alice))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].message").value("hi alice"));
        mvc.perform(get("/notifications").header("X-User-Id", alice).param("customerId", bob.toString()))
                .andExpect(jsonPath("$[0].message").value("hi alice")); // non-admin can't impersonate via the param
        mvc.perform(get("/notifications").header("X-User-Id", UUID.randomUUID()).header("X-User-Role", "ADMIN").param("customerId", bob.toString()))
                .andExpect(jsonPath("$[0].message").value("hi bob"));
        mvc.perform(get("/notifications").header("X-User-Id", alice).param("orderId", order.toString()))
                .andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get("/notifications").header("X-User-Id", alice).param("orderId", UUID.randomUUID().toString()))
                .andExpect(jsonPath("$").isEmpty());
        mvc.perform(get("/notifications")).andExpect(status().isUnauthorized());
    }
}
