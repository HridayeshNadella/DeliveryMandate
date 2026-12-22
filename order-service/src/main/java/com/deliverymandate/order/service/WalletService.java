package com.deliverymandate.order.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * Balances live in the same database as orders, so every money movement commits or rolls back together with the order
 * state change that caused it.
 */
@Service
public class WalletService {
    public static final String SHOP = "SHOP";
    public static final String PLATFORM = "PLATFORM";

    /** Each shop's takings are kept apart, under its owner's id. */
    public static String shopAccount(java.util.UUID ownerId) {
        return "SHOP:" + ownerId;
    }

    private final JdbcTemplate jdbc;

    public WalletService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public BigDecimal balance(String account) {
        List<BigDecimal> rows = jdbc.queryForList("select balance from wallet_balance where account = ?", BigDecimal.class, account);
        return rows.isEmpty() ? BigDecimal.ZERO.setScale(2) : rows.get(0);
    }

    @Transactional
    public void credit(String account, BigDecimal amount) {
        jdbc.update("insert into wallet_balance(account, balance) values (?, ?) "
                + "on conflict (account) do update set balance = wallet_balance.balance + excluded.balance", account, amount);
    }

    /** Conditional update, so two orders placed at once can't both spend the same money. */
    @Transactional
    public void debit(String account, BigDecimal amount) {
        if (amount.signum() == 0) {
            return;
        }
        int updated = jdbc.update("update wallet_balance set balance = balance - ? where account = ? and balance >= ?",
                amount, account, amount);
        if (updated == 0) {
            throw new InsufficientBalanceException(amount.subtract(balance(account)).setScale(2, RoundingMode.HALF_UP));
        }
    }
}
