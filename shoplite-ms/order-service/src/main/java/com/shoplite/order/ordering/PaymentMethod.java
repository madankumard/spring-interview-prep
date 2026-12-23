package com.shoplite.order.ordering;

import java.util.Arrays;

public enum PaymentMethod {
    CARD("CC"),
    PAYPAL("PP"),
    CASH_ON_HAND("COD");

    private final String code;

    PaymentMethod(String code) {
        this.code = code;
    }
    public String getCode() {
        return code;
    }

    public static PaymentMethod fromCode(String code) {
        return Arrays.stream(values())
                .filter(method -> method.code.equals(code))
                .findFirst().orElseThrow(() -> new IllegalArgumentException("Unknown payment method code: " + code));
    }
}
