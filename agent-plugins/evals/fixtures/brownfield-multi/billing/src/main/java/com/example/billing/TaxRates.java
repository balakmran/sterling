package com.example.billing;

import java.math.BigDecimal;

public final class TaxRates {
    private TaxRates() {}

    public static BigDecimal forCountry(String country) {
        if (country.equals("GB")) {
            return new BigDecimal("0.2");
        }
        return BigDecimal.ZERO;
    }
}
