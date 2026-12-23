package com.shoplite.product.pricing;

public class UnsupportedCurrencyException extends RuntimeException {

    private final String currency;

    public UnsupportedCurrencyException(String currency) {
        super("Currency '" + currency + "' is not supported");
        this.currency = currency;
    }

    public String getCurrency() {
        return currency;
    }
}
