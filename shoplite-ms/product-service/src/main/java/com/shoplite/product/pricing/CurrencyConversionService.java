package com.shoplite.product.pricing;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class CurrencyConversionService {
    private static final Logger log = LoggerFactory.getLogger(CurrencyConversionService.class);
    private static final String EXCHANGE_RATES = "exchangeRates";

    private final ExchangeRateClient exchangeRateClient;
    private final Map<String, ExchangeRates> lastKnownRates = new ConcurrentHashMap<>();

    public CurrencyConversionService(ExchangeRateClient exchangeRateClient) {
        this.exchangeRateClient = exchangeRateClient;
    }

    // Retry is the outer layer: it retries through the circuit breaker, and its fallback answers last
    @Retry(name = EXCHANGE_RATES, fallbackMethod = "convertWithLastKnownRate")
    @CircuitBreaker(name = EXCHANGE_RATES)
    public ConvertedAmount convert(BigDecimal amount, String from, String to) {
        if (from.equals(to)) {
            return new ConvertedAmount(amount, to, LocalDate.now());
        }

        ExchangeRates exchangeRates;
        try {
            exchangeRates = exchangeRateClient.latest(from, to);
        } catch (HttpClientErrorException.NotFound ex) {
            throw new UnsupportedCurrencyException(to);
        } catch (RestClientException ex) {
            log.warn("Exchange rate lookup failed for {} -> {}: {}", from, to, ex.getMessage());
            throw new ExchangeRateUnavailableException(ex);
        }

        BigDecimal rate = exchangeRates.rates().get(to);
        if (rate == null) {
            throw new UnsupportedCurrencyException(to);
        }
        lastKnownRates.put(pairKey(from, to), exchangeRates);
        log.info("Converted {} {} -> {} at rate {} ({})", amount, from, to, rate, exchangeRates.date());
        return toConvertedAmount(amount, to, rate, exchangeRates.date());
    }

    // all retries failed
    private ConvertedAmount convertWithLastKnownRate(BigDecimal amount, String from, String to,
                                                     ExchangeRateUnavailableException ex) {
        return fromLastKnownRate(amount, from, to, ex);
    }

    // circuit breaker is open: the remote API was not called at all
    private ConvertedAmount convertWithLastKnownRate(BigDecimal amount, String from, String to,
                                                     CallNotPermittedException ex) {
        return fromLastKnownRate(amount, from, to, ex);
    }

    private ConvertedAmount fromLastKnownRate(BigDecimal amount, String from, String to, RuntimeException cause) {
        ExchangeRates cached = lastKnownRates.get(pairKey(from, to));
        if (cached == null) {
            throw cause instanceof ExchangeRateUnavailableException unavailable
                    ? unavailable
                    : new ExchangeRateUnavailableException(cause);
        }
        log.warn("Exchange rates unavailable ({}), using last known {} -> {} rate from {}",
                cause.getMessage(), from, to, cached.date());
        return toConvertedAmount(amount, to, cached.rates().get(to), cached.date());
    }

    private static ConvertedAmount toConvertedAmount(BigDecimal amount, String currency, BigDecimal rate, LocalDate rateDate) {
        return new ConvertedAmount(amount.multiply(rate).setScale(2, RoundingMode.HALF_EVEN), currency, rateDate);
    }

    private static String pairKey(String from, String to) {
        return from + "->" + to;
    }
}
