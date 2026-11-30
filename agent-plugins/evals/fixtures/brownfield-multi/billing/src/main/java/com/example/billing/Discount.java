package com.example.billing;

import java.math.BigDecimal;

public class Discount {
    private final BigDecimal rate;

    public Discount(BigDecimal rate) {
        this.rate = rate;
    }

    public BigDecimal apply(BigDecimal amount) {
        return amount.subtract(amount.multiply(rate));
    }
}
