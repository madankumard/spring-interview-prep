package com.shoplite.pricing;

public class ExchangeRateUnavailableException extends RuntimeException {

    public ExchangeRateUnavailableException(Throwable cause) {
        super("Exchange rate service is unavailable", cause);
    }
}
