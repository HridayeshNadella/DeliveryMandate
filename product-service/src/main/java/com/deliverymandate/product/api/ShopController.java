package com.deliverymandate.product.api;

import com.deliverymandate.product.domain.Shop;
import com.deliverymandate.product.domain.ShopRepository;
import com.deliverymandate.web.GatewayHeaders;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/** Shops: an owner makes one, customers open it by its slug, the admin can suspend it. Roles are also checked here. */
@RestController
public class ShopController {

    public record CreateShopRequest(@NotBlank @Size(min = 2, max = 80) String name) {
    }

    public record ShopResponse(UUID id, String name, String slug, String status) {
        static ShopResponse from(Shop s) {
            return new ShopResponse(s.getId(), s.getName(), s.getSlug(), s.getStatus().name());
        }
    }

    private static final Set<String> RESERVED = Set.of("mine", "new", "admin", "owner");

    private final ShopRepository shops;

    public ShopController(ShopRepository shops) {
        this.shops = shops;
    }

    @PostMapping("/shops")
    @Transactional
    @ResponseStatus(HttpStatus.CREATED)
    public ShopResponse create(@RequestHeader(value = GatewayHeaders.USER_ID, required = false) UUID userId,
                               @RequestHeader(value = GatewayHeaders.USER_ROLE, required = false) String role,
                               @Valid @RequestBody CreateShopRequest req) {
        requireOwner(userId, role);
        if (shops.findByOwnerId(userId).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "You already have a shop");
        }
        try {
            return ShopResponse.from(shops.saveAndFlush(new Shop(userId, req.name().trim(), freeSlug(req.name()))));
        } catch (DataIntegrityViolationException e) { // two requests at once
            throw new ResponseStatusException(HttpStatus.CONFLICT, "You already have a shop");
        }
    }

    @GetMapping("/shops/mine")
    public ShopResponse mine(@RequestHeader(value = GatewayHeaders.USER_ID, required = false) UUID userId,
                             @RequestHeader(value = GatewayHeaders.USER_ROLE, required = false) String role) {
        requireOwner(userId, role);
        return shops.findByOwnerId(userId).map(ShopResponse::from)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "You have not set up a shop yet"));
    }

    /** What a customer's link opens. Public. */
    @GetMapping("/shops/{slug}")
    public ShopResponse bySlug(@PathVariable("slug") String slug) {
        return shops.findBySlug(slug).map(ShopResponse::from)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "There is no shop at this link"));
    }

    @GetMapping("/admin/shops")
    public List<ShopResponse> all(@RequestHeader(value = GatewayHeaders.USER_ROLE, required = false) String role) {
        requireAdmin(role);
        return shops.findAllByOrderByCreatedAtDesc().stream().map(ShopResponse::from).toList();
    }

    @PostMapping("/admin/shops/{id}/suspend")
    @Transactional
    public ShopResponse suspend(@PathVariable("id") UUID id, @RequestHeader(value = GatewayHeaders.USER_ROLE, required = false) String role) {
        return setStatus(id, role, Shop.Status.SUSPENDED);
    }

    @PostMapping("/admin/shops/{id}/activate")
    @Transactional
    public ShopResponse activate(@PathVariable("id") UUID id, @RequestHeader(value = GatewayHeaders.USER_ROLE, required = false) String role) {
        return setStatus(id, role, Shop.Status.ACTIVE);
    }

    private ShopResponse setStatus(UUID id, String role, Shop.Status status) {
        requireAdmin(role);
        Shop s = shops.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No such shop"));
        s.setStatus(status);
        return ShopResponse.from(s);
    }

    private String freeSlug(String name) {
        String base = Normalizer.normalize(name, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
        if (base.length() > 40) {
            base = base.substring(0, 40).replaceAll("-+$", "");
        }
        if (base.isEmpty()) {
            base = "shop";
        }
        String slug = base;
        for (int i = 2; RESERVED.contains(slug) || shops.existsBySlug(slug); i++) {
            slug = base + "-" + i;
        }
        return slug;
    }

    static void requireOwner(UUID userId, String role) {
        if (userId == null || !"OWNER".equals(role)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only a shop owner can do this");
        }
    }

    static void requireAdmin(String role) {
        if (!"ADMIN".equals(role)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the admin can do this");
        }
    }
}
