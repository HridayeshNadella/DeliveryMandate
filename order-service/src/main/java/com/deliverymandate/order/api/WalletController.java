package com.deliverymandate.order.api;

import com.deliverymandate.web.GatewayHeaders;
import com.deliverymandate.order.service.WalletService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.UUID;

/** Demo money: a top-up just credits the caller's balance. A real payment provider would sit in front of this. */
@RestController
@RequestMapping("/wallet")
public class WalletController {
    public record TopUpRequest(@NotNull @DecimalMin("1") @DecimalMax("100000") @Digits(integer = 6, fraction = 2) BigDecimal amount) {
    }

    public record BalanceResponse(BigDecimal balance) {
    }

    private final WalletService wallet;

    public WalletController(WalletService wallet) {
        this.wallet = wallet;
    }

    @GetMapping
    public BalanceResponse get(@RequestHeader(GatewayHeaders.USER_ID) UUID userId) {
        return new BalanceResponse(wallet.balance(userId.toString()));
    }

    @PostMapping("/topup")
    public BalanceResponse topUp(@RequestHeader(GatewayHeaders.USER_ID) UUID userId, @Valid @RequestBody TopUpRequest request) {
        wallet.credit(userId.toString(), request.amount());
        return new BalanceResponse(wallet.balance(userId.toString()));
    }
}
