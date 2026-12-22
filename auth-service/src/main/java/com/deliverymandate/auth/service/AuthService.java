package com.deliverymandate.auth.service;

import com.deliverymandate.auth.domain.User;
import com.deliverymandate.auth.domain.UserRepository;
import com.deliverymandate.jwt.JwtTokens;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.Locale;

@Service
public class AuthService {

    public static class EmailAlreadyRegisteredException extends RuntimeException {
        public EmailAlreadyRegisteredException() {
            super("Email already registered");
        }
    }

    public static class InvalidCredentialsException extends RuntimeException {
        public InvalidCredentialsException() {
            super("Invalid email or password");
        }
    }

    public record Token(String accessToken, long expiresInSeconds) {
    }

    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final JwtTokens tokens;
    /** Compared against when the email is unknown so login takes about as long either way (no user enumeration by timing). */
    private final String dummyHash;

    public AuthService(UserRepository users, PasswordEncoder encoder, JwtTokens tokens) {
        this.users = users;
        this.encoder = encoder;
        this.tokens = tokens;
        this.dummyHash = encoder.encode("not-a-real-password");
    }

    public User register(String email, String password, String role) {
        String normalized = normalize(email);
        if (users.findByEmail(normalized).isPresent()) {
            throw new EmailAlreadyRegisteredException();
        }
        try {
            return users.saveAndFlush(new User(normalized, encoder.encode(password), role));
        } catch (DataIntegrityViolationException e) { // lost a race with a concurrent registration
            throw new EmailAlreadyRegisteredException();
        }
    }

    public Token login(String email, String password) {
        User user = users.findByEmail(normalize(email)).orElse(null);
        boolean ok = encoder.matches(password, user == null ? dummyHash : user.getPasswordHash());
        if (user == null || !ok) {
            throw new InvalidCredentialsException();
        }
        return new Token(tokens.issue(user.getId(), user.getEmail(), user.getRole()), tokens.ttl().toSeconds());
    }

    static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
