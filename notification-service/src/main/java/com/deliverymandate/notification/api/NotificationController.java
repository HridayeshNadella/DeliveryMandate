package com.deliverymandate.notification.api;

import com.deliverymandate.notification.domain.Notification;
import com.deliverymandate.notification.domain.NotificationRepository;
import com.deliverymandate.web.GatewayHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Callers only ever see their own notifications; an ADMIN may query another customer via ?customerId=. */
@RestController
@RequestMapping("/notifications")
public class NotificationController {

    public record NotificationResponse(UUID id, UUID orderId, UUID customerId, String type, String message, Instant createdAt) {
        static NotificationResponse from(Notification n) {
            return new NotificationResponse(n.getId(), n.getOrderId(), n.getCustomerId(), n.getType(), n.getMessage(), n.getCreatedAt());
        }
    }

    private final NotificationRepository repository;

    public NotificationController(NotificationRepository repository) {
        this.repository = repository;
    }

    @GetMapping
    public List<NotificationResponse> list(@RequestHeader(GatewayHeaders.USER_ID) UUID userId,
                                           @RequestHeader(value = GatewayHeaders.USER_ROLE, required = false) String role,
                                           @RequestParam(name = "orderId", required = false) UUID orderId,
                                           @RequestParam(name = "customerId", required = false) UUID customerId) {
        UUID target = "ADMIN".equals(role) && customerId != null ? customerId : userId;
        return repository.findByCustomerIdOrderByCreatedAtDesc(target).stream()
                .filter(n -> orderId == null || n.getOrderId().equals(orderId))
                .map(NotificationResponse::from).toList();
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    @ResponseStatus(HttpStatus.UNAUTHORIZED)
    void missingIdentity() {
    }
}
