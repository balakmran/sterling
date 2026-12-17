package com.example.billing;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class InvoiceCalculatorTest {
    @Test
    void sumsLineItems() {
        Invoice invoice = new Invoice(
                "INV-1",
                List.of(new LineItem("Widget", 2, new Money(500, "USD"))));

        Money total = new InvoiceCalculator().total(invoice, "USD");

        assertThat(total.cents()).isEqualTo(1000);
    }
}
