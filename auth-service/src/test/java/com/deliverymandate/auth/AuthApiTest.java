package com.deliverymandate.auth;

import com.deliverymandate.jwt.JwtTokens;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class AuthApiTest {

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        PostgresTestSupport.register(r);
        r.add("app.admin.email", () -> "boss@example.com");
        r.add("app.admin.password", () -> "boss-password-1");
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired JwtTokens tokens;

    private void register(String email, String pw) throws Exception {
        mvc.perform(post("/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + pw + "\"}")).andExpect(status().isCreated());
    }

    private String login(String email, String pw) throws Exception {
        String json = mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + pw + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andReturn().getResponse().getContentAsString();
        return mapper.readTree(json).get("accessToken").asText();
    }

    @Test
    void registerThenLoginIssuesAVerifiableUserToken() throws Exception {
        register("Alice@Example.com", "correct-horse");
        var user = tokens.verify(login("alice@example.COM", "correct-horse")).orElseThrow(); // email is case-insensitive
        assertThat(user.role()).isEqualTo("USER");
        assertThat(user.email()).isEqualTo("alice@example.com");
    }

    @Test
    void ownersSignUpThemselvesAndGetTheOwnerRole() throws Exception {
        mvc.perform(post("/auth/register-owner").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"shop@example.com\",\"password\":\"password-123\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.role").value("OWNER"));
        assertThat(tokens.verify(login("shop@example.com", "password-123")).orElseThrow().role()).isEqualTo("OWNER");
        mvc.perform(post("/auth/register-owner").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"SHOP@example.com\",\"password\":\"password-123\"}")).andExpect(status().isConflict());
    }

    @Test
    void duplicateEmailIs409() throws Exception {
        register("dup@example.com", "password-123");
        mvc.perform(post("/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"DUP@example.com\",\"password\":\"password-123\"}")).andExpect(status().isConflict());
    }

    @Test
    void wrongPasswordAndUnknownUserGetTheSameGeneric401() throws Exception {
        register("bob@example.com", "password-123");
        String a = mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"bob@example.com\",\"password\":\"wrong\"}"))
                .andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();
        String b = mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"nobody@example.com\",\"password\":\"wrong\"}"))
                .andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();
        assertThat(mapper.readTree(a).get("detail")).isEqualTo(mapper.readTree(b).get("detail"));
    }

    @Test
    void validationRejectsBadEmailAndShortPassword() throws Exception {
        mvc.perform(post("/auth/register").contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"nope\",\"password\":\"x\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.email").exists()).andExpect(jsonPath("$.errors.password").exists());
    }

    @Test
    void registrationCannotSelfAssignAdminRole() throws Exception {
        mvc.perform(post("/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"sneaky@example.com\",\"password\":\"password-123\",\"role\":\"ADMIN\"}")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("USER"));
    }

    @Test
    void seededAdminCanLoginWithAdminRole() throws Exception {
        assertThat(tokens.verify(login("boss@example.com", "boss-password-1")).orElseThrow().role()).isEqualTo("ADMIN");
    }

    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;

    @Test
    void passwordIsStoredAsBcryptHashNeverPlaintext() throws Exception {
        register("carol@example.com", "plain-text-pw");
        String hash = jdbc.queryForObject("select password_hash from users where email = 'carol@example.com'", String.class);
        assertThat(hash).startsWith("$2").doesNotContain("plain-text-pw");
    }
}
