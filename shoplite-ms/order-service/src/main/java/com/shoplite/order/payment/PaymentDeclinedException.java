package com.shoplite.order.payment;

import java.math.BigDecimal;

public class PaymentDeclinedException extends Exception {

    private final String reference;

    public PaymentDeclinedException(String reference, BigDecimal amount, String reason) {
        super("Payment of " + amount + " for " + reference + " declined: " + reason);
        this.reference = reference;
    }

   public String getReference() {
        return reference;
   }
}
