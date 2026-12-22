package com.deliverymandate.product.api;

import com.deliverymandate.product.api.ProductDtos.LookupItem;
import com.deliverymandate.product.api.ProductDtos.LookupRequest;
import com.deliverymandate.product.api.ProductDtos.ProductRequest;
import com.deliverymandate.product.api.ProductDtos.ProductResponse;
import com.deliverymandate.product.api.ProductDtos.StockRequest;
import com.deliverymandate.product.client.InventoryClient;
import com.deliverymandate.product.domain.Product;
import com.deliverymandate.product.domain.ProductRepository;
import com.deliverymandate.product.domain.Shop;
import com.deliverymandate.product.domain.ShopRepository;
import com.deliverymandate.web.GatewayHeaders;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Writes belong to the shop owner and only to products of their own shop. The gateway checks the role, and this
 * service checks again and, above all, checks whose product it is.
 */
@RestController
@RequestMapping("/products")
public class ProductController {

    private final ProductRepository repository;
    private final ShopRepository shops;
    private final InventoryClient inventory;

    public ProductController(ProductRepository repository, ShopRepository shops, InventoryClient inventory) {
        this.repository = repository;
        this.shops = shops;
        this.inventory = inventory;
    }

    private Shop myShop(UUID userId, String role) {
        ShopController.requireOwner(userId, role);
        return shops.findByOwnerId(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Set up your shop first"));
    }

    private Product owned(UUID id, Shop shop) {
        Product p = repository.findById(id).orElseThrow(() -> new ProductNotFoundException(id));
        if (!shop.getId().equals(p.getShopId())) {
            throw new ProductNotFoundException(id); // not yours: indistinguishable from missing
        }
        return p;
    }

    @PostMapping
    @Transactional
    public ResponseEntity<ProductResponse> create(@RequestHeader(value = GatewayHeaders.USER_ID, required = false) UUID userId,
                                                  @RequestHeader(value = GatewayHeaders.USER_ROLE, required = false) String role,
                                                  @Valid @RequestBody ProductRequest req) {
        Shop shop = myShop(userId, role);
        Product p = repository.save(new Product(shop.getId(), req.name(), req.description(), req.price(), req.imageUrl(), req.category()));
        var location = ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}").buildAndExpand(p.getId()).toUri();
        return ResponseEntity.created(location).body(ProductResponse.from(p));
    }

    /** The menu of one shop. Without a shop there is nothing to list: menus are never mixed. */
    @GetMapping
    public List<ProductResponse> list(@RequestParam(value = "shopId", required = false) UUID shopId) {
        if (shopId == null) {
            return List.of();
        }
        return repository.findByShopIdAndActiveTrueOrderByNameAsc(shopId).stream().map(ProductResponse::from).toList();
    }

    @GetMapping("/{id}")
    public ProductResponse get(@PathVariable("id") UUID id) {
        return repository.findById(id).map(ProductResponse::from).orElseThrow(() -> new ProductNotFoundException(id));
    }

    @PutMapping("/{id}")
    @Transactional
    public ProductResponse update(@RequestHeader(value = GatewayHeaders.USER_ID, required = false) UUID userId,
                                  @RequestHeader(value = GatewayHeaders.USER_ROLE, required = false) String role,
                                  @PathVariable("id") UUID id, @Valid @RequestBody ProductRequest req) {
        Product p = owned(id, myShop(userId, role));
        p.update(req.name(), req.description(), req.price(), req.imageUrl(), req.category(), req.active() == null || req.active());
        return ProductResponse.from(p);
    }

    /** Soft delete: past orders keep referencing the product id. */
    @DeleteMapping("/{id}")
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deactivate(@RequestHeader(value = GatewayHeaders.USER_ID, required = false) UUID userId,
                           @RequestHeader(value = GatewayHeaders.USER_ROLE, required = false) String role,
                           @PathVariable("id") UUID id) {
        owned(id, myShop(userId, role)).deactivate();
    }

    /** Sets how many of this product the shop has. Only the owner of the product's shop may. */
    @PutMapping("/{id}/stock")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void setStock(@RequestHeader(value = GatewayHeaders.USER_ID, required = false) UUID userId,
                         @RequestHeader(value = GatewayHeaders.USER_ROLE, required = false) String role,
                         @PathVariable("id") UUID id, @Valid @RequestBody StockRequest req) {
        owned(id, myShop(userId, role));
        try {
            inventory.setStock(id, req.available());
        } catch (RuntimeException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "The stock service could not be reached. Try again in a moment.");
        }
    }

    /** Batch lookup for order-service: price plus which shop sells it. Unknown or inactive ids are absent. */
    @PostMapping("/lookup")
    @Transactional(readOnly = true)
    public List<LookupItem> lookup(@Valid @RequestBody LookupRequest req) {
        List<Product> found = repository.findByIdInAndActiveTrue(req.ids());
        Map<UUID, Shop> byId = shops.findAllById(found.stream().map(Product::getShopId).filter(java.util.Objects::nonNull).toList())
                .stream().collect(Collectors.toMap(Shop::getId, Function.identity()));
        return found.stream().map(p -> {
            Shop s = p.getShopId() == null ? null : byId.get(p.getShopId());
            return new LookupItem(p.getId(), p.getPrice(), s == null ? null : s.getId(), s == null ? null : s.getOwnerId(), s != null && s.isOpen());
        }).toList();
    }
}
