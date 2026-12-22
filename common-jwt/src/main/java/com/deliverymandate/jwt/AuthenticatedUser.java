package com.deliverymandate.jwt;

import java.util.UUID;

public record AuthenticatedUser(UUID userId, String email, String role) {
}
