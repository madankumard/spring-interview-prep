package com.shoplite.order.payment;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.context.config.annotation.RefreshScope;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

@Service
@Profile("!prod")
@RefreshScope   // POST /actuator/refresh throws this bean away; the next call builds it with the new limit
public class FakePaymentGateway implements PaymentGateway {

    private final BigDecimal declineAbove;

    public FakePaymentGateway(@Value("${shoplite.payment.sandbox.decline-above}") BigDecimal declineAbove) {
        this.declineAbove = declineAbove;
    }

    @Override
    public String charge(String reference, BigDecimal amount) throws PaymentDeclinedException {
        if (amount.compareTo(declineAbove) > 0) {
            throw new PaymentDeclinedException(reference, amount, "amount exceeds sandbox limit of " + declineAbove);
        }
        return "FAKE charge " + amount + " for " + reference;
    }
}
