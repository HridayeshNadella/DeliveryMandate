package com.deliverymandate.auth.api;

import com.deliverymandate.auth.domain.User;
import com.deliverymandate.auth.service.AuthService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/auth")
public class AuthController {

    public record RegisterRequest(@NotBlank @Email @Size(max = 254) String email,
                                  @NotBlank @Size(min = 8, max = 72) String password) {
    }

    public record LoginRequest(@NotBlank String email, @NotBlank String password) {
    }

    public record UserResponse(UUID id, String email, String role) {
    }

    public record TokenResponse(String accessToken, String tokenType, long expiresIn) {
    }

    private final AuthService auth;

    public AuthController(AuthService auth) {
        this.auth = auth;
    }

    /** Self-registration always creates a plain USER; admins are seeded, never self-assigned. */
    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public UserResponse register(@Valid @RequestBody RegisterRequest req) {
        User u = auth.register(req.email(), req.password(), "USER");
        return new UserResponse(u.getId(), u.getEmail(), u.getRole());
    }

    /** Shop owners sign up themselves. Their shop is created afterwards, by the product service. */
    @PostMapping("/register-owner")
    @ResponseStatus(HttpStatus.CREATED)
    public UserResponse registerOwner(@Valid @RequestBody RegisterRequest req) {
        User u = auth.register(req.email(), req.password(), "OWNER");
        return new UserResponse(u.getId(), u.getEmail(), u.getRole());
    }

    @PostMapping("/login")
    public TokenResponse login(@Valid @RequestBody LoginRequest req) {
        AuthService.Token t = auth.login(req.email(), req.password());
        return new TokenResponse(t.accessToken(), "Bearer", t.expiresInSeconds());
    }
}
