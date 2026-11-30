package com.example.billing;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class PricingTest {
    @Test
    void lineItemMultipliesQuantity() {
        assertThat(new LineItem(3, new BigDecimal("2.50")).total()).isEqualByComparingTo("7.50");
    }

    @Test
    void discountSubtractsItsShare() {
        assertThat(new Discount(new BigDecimal("0.1")).apply(new BigDecimal("50"))).isEqualByComparingTo("45");
    }

    @Test
    void moneyRoundsHalfUp() {
        assertThat(Money.round(new BigDecimal("1.005"))).isEqualTo(new BigDecimal("1.01"));
    }

    @Test
    void paymentTermsAddDays() {
        assertThat(new PaymentTerms(30).dueDate(LocalDate.of(2026, 1, 1))).isEqualTo(LocalDate.of(2026, 1, 31));
    }

    @Test
    void taxRatesByCountry() {
        assertThat(TaxRates.forCountry("GB")).isEqualByComparingTo("0.2");
        assertThat(TaxRates.forCountry("US")).isEqualByComparingTo("0");
    }
}
