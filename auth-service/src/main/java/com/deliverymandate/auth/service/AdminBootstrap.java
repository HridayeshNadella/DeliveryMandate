package com.deliverymandate.auth.service;

import com.deliverymandate.auth.domain.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Component
public class AdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);

    private final AuthService auth;
    private final UserRepository users;
    private final String email;
    private final String password;
    private final String ownerEmail;
    private final String ownerPassword;

    public AdminBootstrap(AuthService auth, UserRepository users,
                          @Value("${app.admin.email:}") String email, @Value("${app.admin.password:}") String password,
                          @Value("${app.owner.email:}") String ownerEmail, @Value("${app.owner.password:}") String ownerPassword) {
        this.auth = auth;
        this.users = users;
        this.email = email;
        this.password = password;
        this.ownerEmail = ownerEmail;
        this.ownerPassword = ownerPassword;
    }

    @Override
    public void run(ApplicationArguments args) {
        seed(email, password, "ADMIN");
        seed(ownerEmail, ownerPassword, "OWNER");
    }

    private void seed(String email, String password, String role) {
        if (email.isBlank() || password.isBlank() || users.findByEmail(email.trim().toLowerCase()).isPresent()) {
            return;
        }
        auth.register(email, password, role);
        log.warn("Seeded {} user {} - change its password outside local dev", role, email);
    }
}
