package com.deliverymandate.inventory.api;

import com.deliverymandate.inventory.domain.Stock;
import com.deliverymandate.inventory.domain.StockRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/** Admin/seed endpoint for stock levels. Not exposed via the gateway. */
@RestController
@RequestMapping("/stock")
public class StockController {

    public record SetStockRequest(@Min(0) int available) {
    }

    public record StockResponse(UUID productId, int available, int capacity) {
        static StockResponse from(Stock s) {
            return new StockResponse(s.getProductId(), s.getAvailable(), s.getCapacity());
        }
    }

    private final StockRepository stockRepository;

    public StockController(StockRepository stockRepository) {
        this.stockRepository = stockRepository;
    }

    @PutMapping("/{productId}")
    public StockResponse set(@PathVariable("productId") UUID productId, @Valid @RequestBody SetStockRequest req) {
        Stock saved = stockRepository.save(new Stock(productId, req.available()));
        return StockResponse.from(saved);
    }

    @GetMapping
    public java.util.List<StockResponse> all() {
        return stockRepository.findAll().stream().map(StockResponse::from).toList();
    }
    @GetMapping("/{productId}")
    public ResponseEntity<StockResponse> get(@PathVariable("productId") UUID productId) {
        return stockRepository.findById(productId)
                .map(s -> ResponseEntity.ok(StockResponse.from(s)))
                .orElse(ResponseEntity.notFound().build());
    }
}
