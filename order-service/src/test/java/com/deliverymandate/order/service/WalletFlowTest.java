package com.deliverymandate.order.service;

import com.deliverymandate.order.PostgresTestSupport;
import com.deliverymandate.order.TestShop;
import com.deliverymandate.order.api.CreateOrderRequest;
import com.deliverymandate.order.client.ProductClient;
import com.deliverymandate.order.domain.IllegalOrderStateException;
import com.deliverymandate.order.domain.Order;
import com.deliverymandate.order.domain.OrderStatus;
import com.deliverymandate.order.outbox.OutboxPoller;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@SpringBootTest
class WalletFlowTest {

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        PostgresTestSupport.register(r);
        r.add("app.orders.release-interval-ms", () -> "3600000");
    }

    @MockBean OutboxPoller poller;
    @MockBean ProductClient products;
    @Autowired OrderService orders;
    @Autowired WalletService wallet;
    @Autowired JdbcTemplate jdbc;

    private UUID customer;
    private BigDecimal shopBefore, platformBefore;

    @BeforeEach
    void setUp() {
        customer = UUID.randomUUID();
        wallet.credit(customer.toString(), new BigDecimal("500.00"));
        shopBefore = wallet.balance(WalletService.shopAccount(com.deliverymandate.order.TestShop.OWNER));
        platformBefore = wallet.balance(WalletService.PLATFORM);
    }

    /** An order for 200.00, so the 1% fee is 2.00. */
    private UUID place() {
        UUID product = UUID.randomUUID();
        when(products.lookup(any())).thenReturn(Map.of(product, com.deliverymandate.order.TestShop.info("100.00")));
        return orders.placeOrder(customer, new CreateOrderRequest(List.of(new CreateOrderRequest.Item(product, 2)))).getId();
    }

    private UUID placeWith(com.deliverymandate.order.client.ProductClient.ProductInfo info, String seat) {
        UUID product = UUID.randomUUID();
        when(products.lookup(any())).thenReturn(Map.of(product, info));
        return orders.placeOrder(customer, new CreateOrderRequest(List.of(new CreateOrderRequest.Item(product, 2)), null, seat)).getId();
    }

    private void accept(UUID id) {
        orders.applyInventoryResult(id, true);
        endWindow(id);
        orders.release(id);
    }

    private void endWindow(UUID id) {
        jdbc.update("update orders set created_at = now() - interval '10 minutes' where id = ?", id);
    }

    private void assertBalances(String customerHas, String shopGained, String platformGained) {
        assertThat(wallet.balance(customer.toString())).isEqualByComparingTo(customerHas);
        assertThat(wallet.balance(WalletService.shopAccount(com.deliverymandate.order.TestShop.OWNER)).subtract(shopBefore)).isEqualByComparingTo(shopGained);
        assertThat(wallet.balance(WalletService.PLATFORM).subtract(platformBefore)).isEqualByComparingTo(platformGained);
    }

    @Test
    void placingChargesItemsPlusFeeAndPaysNobodyYet() {
        place();
        assertBalances("298.00", "0", "0");
    }

    @Test
    void notEnoughMoneyRejectsTheOrderAndWritesNothing() {
        jdbc.update("update wallet_balance set balance = 201.99 where account = ?", customer.toString());
        long before = jdbc.queryForObject("select count(*) from orders where customer_id = ?", Long.class, customer);
        assertThatThrownBy(this::place).isInstanceOf(InsufficientBalanceException.class).hasMessageContaining("0.01");
        assertThat(jdbc.queryForObject("select count(*) from orders where customer_id = ?", Long.class, customer)).isEqualTo(before);
        assertBalances("201.99", "0", "0");
    }

    @Test
    void cancelInsideTheWindowRefundsExactlyOnce() {
        UUID id = place();
        orders.cancelByCustomer(id);
        orders.cancelByCustomer(id);
        assertBalances("500.00", "0", "0");
    }

    @Test
    void cancelAfterTheWindowIsRefused() {
        UUID id = place();
        endWindow(id);
        assertThatThrownBy(() -> orders.cancelByCustomer(id)).isInstanceOf(IllegalOrderStateException.class);
        assertBalances("298.00", "0", "0");
    }

    @Test
    void outOfStockRefundsExactlyOnce() {
        UUID id = place();
        orders.applyInventoryResult(id, false);
        orders.applyInventoryResult(id, false);
        assertBalances("500.00", "0", "0");
    }

    @Test
    void nothingIsReleasedBeforeTheWindowEnds() {
        UUID id = place();
        orders.applyInventoryResult(id, true);
        orders.release(id);
        assertThat(orders.getOrder(id).getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        assertBalances("298.00", "0", "0");
    }

    @Test
    void releasePaysShopAndPlatformExactlyOnce() {
        UUID id = place();
        orders.applyInventoryResult(id, true);
        endWindow(id);
        orders.release(id);
        orders.release(id);
        Order o = orders.getOrder(id);
        assertThat(o.getStatus()).isEqualTo(OrderStatus.ACCEPTED);
        assertThat(o.getPickupCode()).matches("\\d{6}");
        assertBalances("298.00", "200.00", "2.00");
    }

    @Test
    void aCancelledOrderIsNeverPaidOut() {
        UUID id = place();
        orders.applyInventoryResult(id, true);
        orders.cancelByCustomer(id);
        endWindow(id);
        orders.release(id);
        assertBalances("500.00", "0", "0");
    }

    @Test
    void aReleasedOrderCannotBeRefunded() {
        UUID id = place();
        orders.applyInventoryResult(id, true);
        endWindow(id);
        orders.release(id);
        assertThatThrownBy(() -> orders.cancel(id, "anything")).isInstanceOf(IllegalOrderStateException.class);
        assertBalances("298.00", "200.00", "2.00");
    }

    @Test
    void ordersFromBeforeWalletsAreNeitherPaidOutNorRefunded() {
        UUID id = place();
        jdbc.update("update orders set paid = false where id = ?", id);
        orders.applyInventoryResult(id, true);
        endWindow(id);
        orders.release(id);
        orders.cancel(id, "x");
        assertBalances("298.00", "0", "0");
    }

    @Test
    void servingNeedsTheRightOtpAndWorksOnce() {
        UUID id = place();
        orders.applyInventoryResult(id, true);
        endWindow(id);
        orders.release(id);
        String code = orders.getOrder(id).getPickupCode();
        assertThatThrownBy(() -> orders.serve(id, com.deliverymandate.order.TestShop.OWNER, code)).isInstanceOf(IllegalOrderStateException.class); // not ready yet
        orders.markReady(id, com.deliverymandate.order.TestShop.OWNER);
        assertThatThrownBy(() -> orders.markReady(id, com.deliverymandate.order.TestShop.OWNER)).isInstanceOf(IllegalOrderStateException.class);
        assertThatThrownBy(() -> orders.serve(id, com.deliverymandate.order.TestShop.OWNER, "not-it")).isInstanceOf(WrongPickupCodeException.class);
        orders.serve(id, com.deliverymandate.order.TestShop.OWNER, code);
        assertThat(orders.getOrder(id).getStatus()).isEqualTo(OrderStatus.SERVED);
        assertThatThrownBy(() -> orders.serve(id, com.deliverymandate.order.TestShop.OWNER, code)).isInstanceOf(IllegalOrderStateException.class);
    }

    @Test
    void anOrderIsPaidToItsOwnShopOnly() {
        UUID otherOwner = UUID.randomUUID();
        BigDecimal before = wallet.balance(WalletService.shopAccount(otherOwner));
        accept(placeWith(TestShop.info("100.00", UUID.randomUUID(), otherOwner, true), null));
        assertThat(wallet.balance(WalletService.shopAccount(otherOwner)).subtract(before)).isEqualByComparingTo("200.00");
        assertBalances("298.00", "0", "2.00");
    }

    @Test
    void anotherShopCannotSeeReadyOrServeThisOrder() {
        UUID id = place();
        accept(id);
        assertThatThrownBy(() -> orders.markReady(id, UUID.randomUUID())).isInstanceOf(OrderNotFoundException.class);
        assertThatThrownBy(() -> orders.serve(id, UUID.randomUUID(), orders.getOrder(id).getPickupCode())).isInstanceOf(OrderNotFoundException.class);
        assertThat(orders.shopOrders(UUID.randomUUID())).isEmpty();
        assertThat(orders.shopOrders(TestShop.OWNER)).extracting(Order::getId).contains(id);
        assertThat(orders.getOrder(id).getStatus()).isEqualTo(OrderStatus.ACCEPTED);
    }

    @Test
    void aBasketFromTwoShopsIsRejectedAndChargesNothing() {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        when(products.lookup(any())).thenReturn(Map.of(a, TestShop.info("10.00"),
                b, TestShop.info("10.00", UUID.randomUUID(), UUID.randomUUID(), true)));
        assertThatThrownBy(() -> orders.placeOrder(customer, new CreateOrderRequest(
                List.of(new CreateOrderRequest.Item(a, 1), new CreateOrderRequest.Item(b, 1)))))
                .isInstanceOf(MixedShopsException.class);
        assertBalances("500.00", "0", "0");
    }

    @Test
    void aSuspendedShopTakesNoOrders() {
        assertThatThrownBy(() -> placeWith(TestShop.info("10.00", TestShop.SHOP, TestShop.OWNER, false), null))
                .isInstanceOf(ShopClosedException.class);
        assertBalances("500.00", "0", "0");
    }

    @Test
    void aProductWithNoShopCannotBeOrdered() {
        assertThatThrownBy(() -> placeWith(new com.deliverymandate.order.client.ProductClient.ProductInfo(new BigDecimal("5"), null, null, false), null))
                .isInstanceOf(UnknownProductException.class);
        assertBalances("500.00", "0", "0");
    }

    @Test
    void theSeatIsStoredTrimmedOrLeftEmpty() {
        assertThat(orders.getOrder(placeWith(TestShop.info("1.00"), "  12 ")).getSeat()).isEqualTo("12");
        assertThat(orders.getOrder(placeWith(TestShop.info("1.00"), "   ")).getSeat()).isNull();
    }
}
