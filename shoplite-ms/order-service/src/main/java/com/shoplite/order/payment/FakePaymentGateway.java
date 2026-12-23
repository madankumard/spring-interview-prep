package com.shoplite.order.payment;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

@Service
@Profile("!prod")
public class FakePaymentGateway implements PaymentGateway {

    private static final BigDecimal DECLINE_ABOVE = new BigDecimal("5000.00");

    @Override
    public String charge(String reference, BigDecimal amount) throws PaymentDeclinedException {
        if (amount.compareTo(DECLINE_ABOVE) > 0) {
            throw new PaymentDeclinedException(reference, amount, "amount exceeds sandbox limit");
        }
        return "FAKE charge " + amount + " for " + reference;
    }
}
