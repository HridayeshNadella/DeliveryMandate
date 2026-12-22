package com.deliverymandate.gateway;

import com.deliverymandate.gateway.SecurityPolicy.Access;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

import static org.assertj.core.api.Assertions.assertThat;

class SecurityPolicyTest {

    @Test
    void policyTable() {
        assertThat(SecurityPolicy.required(HttpMethod.POST, "/auth/login")).isEqualTo(Access.PUBLIC);
        assertThat(SecurityPolicy.required(HttpMethod.POST, "/auth/register")).isEqualTo(Access.PUBLIC);
        assertThat(SecurityPolicy.required(HttpMethod.GET, "/products")).isEqualTo(Access.PUBLIC);
        assertThat(SecurityPolicy.required(HttpMethod.GET, "/products/abc")).isEqualTo(Access.PUBLIC);
        assertThat(SecurityPolicy.required(HttpMethod.POST, "/products")).isEqualTo(Access.OWNER);
        assertThat(SecurityPolicy.required(HttpMethod.PUT, "/products/abc")).isEqualTo(Access.OWNER);
        assertThat(SecurityPolicy.required(HttpMethod.DELETE, "/products/abc")).isEqualTo(Access.OWNER);
        assertThat(SecurityPolicy.required(HttpMethod.POST, "/products/lookup")).isEqualTo(Access.OWNER);
        assertThat(SecurityPolicy.required(HttpMethod.PUT, "/admin/stock/x")).isEqualTo(Access.ADMIN);
        assertThat(SecurityPolicy.required(HttpMethod.POST, "/shops")).isEqualTo(Access.OWNER);
        assertThat(SecurityPolicy.required(HttpMethod.GET, "/shops/mine")).isEqualTo(Access.OWNER);
        assertThat(SecurityPolicy.required(HttpMethod.GET, "/shops/corner-pizza")).isEqualTo(Access.PUBLIC);
        assertThat(SecurityPolicy.required(HttpMethod.PUT, "/shops/corner-pizza")).isEqualTo(Access.OWNER);
        assertThat(SecurityPolicy.required(HttpMethod.GET, "/admin/shops")).isEqualTo(Access.ADMIN);
        assertThat(SecurityPolicy.required(HttpMethod.POST, "/admin/shops/1/suspend")).isEqualTo(Access.ADMIN);
        assertThat(SecurityPolicy.required(HttpMethod.PUT, "/products/abc/stock")).isEqualTo(Access.OWNER);
        assertThat(SecurityPolicy.required(HttpMethod.POST, "/auth/register-owner")).isEqualTo(Access.PUBLIC);
        assertThat(SecurityPolicy.required(HttpMethod.GET, "/owner/orders")).isEqualTo(Access.OWNER);
        assertThat(SecurityPolicy.required(HttpMethod.POST, "/owner/orders/1/serve")).isEqualTo(Access.OWNER);
        assertThat(SecurityPolicy.required(HttpMethod.GET, "/admin/earnings")).isEqualTo(Access.ADMIN);
        assertThat(SecurityPolicy.required(HttpMethod.GET, "/stock-levels")).isEqualTo(Access.PUBLIC);
        assertThat(SecurityPolicy.required(HttpMethod.PUT, "/stock-levels")).isEqualTo(Access.AUTHENTICATED);
        assertThat(SecurityPolicy.required(HttpMethod.GET, "/wallet")).isEqualTo(Access.AUTHENTICATED);
        assertThat(SecurityPolicy.required(HttpMethod.GET, "/orders")).isEqualTo(Access.AUTHENTICATED);
        assertThat(SecurityPolicy.required(HttpMethod.POST, "/orders/1/cancel")).isEqualTo(Access.AUTHENTICATED);
        assertThat(SecurityPolicy.required(HttpMethod.GET, "/notifications")).isEqualTo(Access.AUTHENTICATED);
        assertThat(SecurityPolicy.required(HttpMethod.GET, "/something-new")).as("unknown paths default to protected").isEqualTo(Access.AUTHENTICATED);
    }

    @Test
    void lookalikePathsDoNotSneakIntoPublicRules() {
        assertThat(SecurityPolicy.required(HttpMethod.GET, "/productsfoo")).isEqualTo(Access.AUTHENTICATED);
        assertThat(SecurityPolicy.required(HttpMethod.GET, "/authx")).isEqualTo(Access.AUTHENTICATED);
    }
}
