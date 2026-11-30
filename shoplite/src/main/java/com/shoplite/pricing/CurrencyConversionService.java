package com.shoplite.pricing;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;

@Service
public class CurrencyConversionService {
    private static final Logger log = LoggerFactory.getLogger(CurrencyConversionService.class);

    private final ExchangeRateClient exchangeRateClient;

    public CurrencyConversionService(ExchangeRateClient exchangeRateClient) {
        this.exchangeRateClient = exchangeRateClient;
    }

    public ConvertedAmount convert(BigDecimal amount, String from, String to) {
        if(from.equals(to)) {
            return new ConvertedAmount(amount, to, LocalDate.now());
        }

        ExchangeRates exchangeRates;
        try{
            exchangeRates = exchangeRateClient.latest(from, to);
        }catch (HttpClientErrorException.NotFound ex){
            throw new UnsupportedCurrencyException(to);
        }catch (RestClientException ex){
            log.warn("Exchange rate lookup failed for {} -> {}", from, to, ex);
            throw new ExchangeRateUnavailableException(ex);
        }

        BigDecimal rate = exchangeRates.rates().get(to);

        if(rate == null) {
            throw new UnsupportedCurrencyException(to);
        }
        log.info("Converted {} {} -> {} at rate {} ({})", amount, from, to, rate, exchangeRates.date());
        return new ConvertedAmount(amount.multiply(rate).setScale(2, RoundingMode.HALF_EVEN), to, exchangeRates.date());
    }
}
