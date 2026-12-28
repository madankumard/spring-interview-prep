package com.shoplite.order.payment;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@DisplayName("FakePaymentGateway (sandbox limit 300.00)")
class FakePaymentGatewayTest {

    private static final BigDecimal LIMIT = new BigDecimal("300.00");

    private FakePaymentGateway gateway;

    @BeforeEach
    void createGateway() {
        // a new instance per test method: no state leaks from one test into the next
        gateway = new FakePaymentGateway(LIMIT);
    }

    @ParameterizedTest(name = "{0} is approved")
    @ValueSource(strings = {"0.01", "24.99", "299.99", "300.00", "300"})
    void approvesAmountsUpToTheLimit(String amount) throws PaymentDeclinedException {
        String receipt = gateway.charge("ORD-1", new BigDecimal(amount));

        assertThat(receipt).startsWith("FAKE charge").endsWith("for ORD-1");
    }

    @ParameterizedTest(name = "{0} is declined")
    @CsvSource({
            "300.01, ORD-2",
            "498.00, ORD-3",
            "10000,  ORD-4"
    })
    void declinesAmountsAboveTheLimit(BigDecimal amount, String reference) {
        assertThatThrownBy(() -> gateway.charge(reference, amount))
                .isInstanceOf(PaymentDeclinedException.class)
                .hasMessageContaining("exceeds sandbox limit of 300.00")
                .extracting("reference").isEqualTo(reference);
    }

    @Test
    @DisplayName("a declined charge says which order and why")
    void declineCarriesReferenceAndReason() {
        // JUnit's own assertions: assertThrows returns the exception, assertAll reports every failed check at once
        PaymentDeclinedException ex = assertThrows(PaymentDeclinedException.class,
                () -> gateway.charge("ORD-5", new BigDecimal("500.00")));

        assertAll(
                () -> assertEquals("ORD-5", ex.getReference()),
                () -> assertEquals("Payment of 500.00 for ORD-5 declined: amount exceeds sandbox limit of 300.00",
                        ex.getMessage()));
    }
}
