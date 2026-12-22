package com.deliverymandate.product;

import com.deliverymandate.product.client.InventoryClient;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class ProductApiTest {

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        PostgresTestSupport.register(r);
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @MockBean InventoryClient inventory;

    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, UUID user, String role) {
        return b.header("X-User-Id", user).header("X-User-Role", role).contentType(MediaType.APPLICATION_JSON);
    }

    private String shop(UUID owner, String name) throws Exception {
        String json = mvc.perform(as(post("/shops"), owner, "OWNER").content("{\"name\":\"" + name + "\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return mapper.readTree(json).get("id").asText();
    }

    private String product(UUID owner, String name, String price) throws Exception {
        String json = mvc.perform(as(post("/products"), owner, "OWNER").content("{\"name\":\"" + name + "\",\"price\":" + price + "}"))
                .andExpect(status().isCreated()).andExpect(header().exists("Location")).andReturn().getResponse().getContentAsString();
        return mapper.readTree(json).get("id").asText();
    }

    @Test
    void ownerMakesAShopThenAddsAProductThatShowsOnlyOnThatShopsMenu() throws Exception {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        String shopA = shop(a, "Corner Pizza " + a), shopB = shop(b, "Tea House " + b);
        String id = product(a, "Margherita", "9.50");

        mvc.perform(get("/products").param("shopId", shopA)).andExpect(jsonPath("$[?(@.id=='" + id + "')]").exists());
        mvc.perform(get("/products").param("shopId", shopB)).andExpect(jsonPath("$").isEmpty());
        mvc.perform(get("/products")).andExpect(jsonPath("$").isEmpty());
        mvc.perform(get("/products/" + id)).andExpect(status().isOk()).andExpect(jsonPath("$.shopId").value(shopA))
                .andExpect(jsonPath("$.price").value(9.5));
    }

    @Test
    void shopHasAReadableLinkAndSameNamesGetDifferentLinks() throws Exception {
        String name = "Cafe Zoë " + UUID.randomUUID().toString().substring(0, 6);
        String first = mapper.readTree(mvc.perform(as(post("/shops"), UUID.randomUUID(), "OWNER").content("{\"name\":\"" + name + "\"}"))
                .andReturn().getResponse().getContentAsString()).get("slug").asText();
        String second = mapper.readTree(mvc.perform(as(post("/shops"), UUID.randomUUID(), "OWNER").content("{\"name\":\"" + name + "\"}"))
                .andReturn().getResponse().getContentAsString()).get("slug").asText();
        assertThat(first).startsWith("cafe-zoe-").doesNotContain(" ");
        assertThat(second).isEqualTo(first + "-2");
        mvc.perform(get("/shops/" + first)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACTIVE"));
        mvc.perform(get("/shops/no-such-shop")).andExpect(status().isNotFound());
    }

    @Test
    void oneShopPerOwnerAndOnlyOwnersMakeShops() throws Exception {
        UUID owner = UUID.randomUUID();
        shop(owner, "First " + owner);
        mvc.perform(as(post("/shops"), owner, "OWNER").content("{\"name\":\"Second\"}")).andExpect(status().isConflict());
        mvc.perform(as(post("/shops"), UUID.randomUUID(), "USER").content("{\"name\":\"Nope\"}")).andExpect(status().isForbidden());
        mvc.perform(as(post("/shops"), UUID.randomUUID(), "ADMIN").content("{\"name\":\"Nope\"}")).andExpect(status().isForbidden());
        mvc.perform(post("/shops").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Nope\"}")).andExpect(status().isForbidden());
        mvc.perform(as(get("/shops/mine"), owner, "OWNER")).andExpect(status().isOk());
        mvc.perform(as(get("/shops/mine"), UUID.randomUUID(), "OWNER")).andExpect(status().isNotFound());
    }

    @Test
    void youCannotAddProductsWithoutAShopOrWithoutBeingAnOwner() throws Exception {
        String body = "{\"name\":\"X\",\"price\":1}";
        mvc.perform(as(post("/products"), UUID.randomUUID(), "OWNER").content(body)).andExpect(status().isForbidden());
        mvc.perform(as(post("/products"), UUID.randomUUID(), "USER").content(body)).andExpect(status().isForbidden());
        mvc.perform(post("/products").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
    }

    @Test
    void anotherOwnerCannotChangeRemoveOrRestockYourProduct() throws Exception {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        shop(a, "Owner A " + a); shop(b, "Owner B " + b);
        String id = product(a, "Burger", "5.00");

        mvc.perform(as(put("/products/" + id), b, "OWNER").content("{\"name\":\"Hijacked\",\"price\":0.01}")).andExpect(status().isNotFound());
        mvc.perform(as(delete("/products/" + id), b, "OWNER")).andExpect(status().isNotFound());
        mvc.perform(as(put("/products/" + id + "/stock"), b, "OWNER").content("{\"available\":5}")).andExpect(status().isNotFound());
        verifyNoInteractions(inventory);
        mvc.perform(get("/products/" + id)).andExpect(jsonPath("$.name").value("Burger")).andExpect(jsonPath("$.active").value(true));
    }

    @Test
    void ownerRestocksOwnProductThroughInventory() throws Exception {
        UUID a = UUID.randomUUID();
        shop(a, "Stock shop " + a);
        String id = product(a, "Soup", "3.00");
        mvc.perform(as(put("/products/" + id + "/stock"), a, "OWNER").content("{\"available\":12}")).andExpect(status().isNoContent());
        verify(inventory).setStock(UUID.fromString(id), 12);
        mvc.perform(as(put("/products/" + id + "/stock"), a, "OWNER").content("{\"available\":-1}")).andExpect(status().isBadRequest());
    }

    @Test
    void updateChangesPriceAndSoftDeleteHidesFromListAndLookup() throws Exception {
        UUID a = UUID.randomUUID();
        String shopId = shop(a, "Update shop " + a);
        String id = product(a, "Burger", "5.00");
        mvc.perform(as(put("/products/" + id), a, "OWNER").content("{\"name\":\"Burger XL\",\"price\":7.25}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.price").value(7.25));

        mvc.perform(post("/products/lookup").contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[\"" + id + "\"]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].price").value(7.25))
                .andExpect(jsonPath("$[0].shopId").value(shopId)).andExpect(jsonPath("$[0].ownerId").value(a.toString()))
                .andExpect(jsonPath("$[0].shopOpen").value(true));

        mvc.perform(as(delete("/products/" + id), a, "OWNER")).andExpect(status().isNoContent());
        mvc.perform(get("/products").param("shopId", shopId)).andExpect(jsonPath("$").isEmpty());
        mvc.perform(post("/products/lookup").contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[\"" + id + "\"]}"))
                .andExpect(jsonPath("$").isEmpty());
        mvc.perform(get("/products/" + id)).andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));
    }

    @Test
    void validationAndNotFound() throws Exception {
        UUID a = UUID.randomUUID();
        shop(a, "Validation shop " + a);
        mvc.perform(as(post("/products"), a, "OWNER").content("{\"name\":\"\",\"price\":-1}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.name").exists()).andExpect(jsonPath("$.errors.price").exists());
        mvc.perform(get("/products/00000000-0000-0000-0000-000000000000")).andExpect(status().isNotFound());
        mvc.perform(get("/products/abc")).andExpect(status().isBadRequest());
    }

    @Test
    void adminSeesAndSuspendsShopsAndLookupReportsItClosed() throws Exception {
        UUID a = UUID.randomUUID();
        String shopId = shop(a, "Suspend me " + a);
        String id = product(a, "Tea", "1.00");

        mvc.perform(as(get("/admin/shops"), a, "OWNER")).andExpect(status().isForbidden());
        mvc.perform(as(get("/admin/shops"), UUID.randomUUID(), "ADMIN")).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id=='" + shopId + "')]").exists());
        mvc.perform(as(post("/admin/shops/" + shopId + "/suspend"), a, "OWNER")).andExpect(status().isForbidden());

        mvc.perform(as(post("/admin/shops/" + shopId + "/suspend"), UUID.randomUUID(), "ADMIN")).andExpect(jsonPath("$.status").value("SUSPENDED"));
        mvc.perform(post("/products/lookup").contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[\"" + id + "\"]}"))
                .andExpect(jsonPath("$[0].shopOpen").value(false));
        mvc.perform(as(post("/admin/shops/" + shopId + "/activate"), UUID.randomUUID(), "ADMIN")).andExpect(jsonPath("$.status").value("ACTIVE"));
        mvc.perform(post("/products/lookup").contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[\"" + id + "\"]}"))
                .andExpect(jsonPath("$[0].shopOpen").value(true));
    }
}
