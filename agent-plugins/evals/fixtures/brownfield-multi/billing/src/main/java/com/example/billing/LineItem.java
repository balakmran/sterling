package com.example.billing;

import java.math.BigDecimal;

public class LineItem {
    private final int quantity;
    private final BigDecimal unitPrice;

    public LineItem(int quantity, BigDecimal unitPrice) {
        this.quantity = quantity;
        this.unitPrice = unitPrice;
    }

    public BigDecimal total() {
        return unitPrice.multiply(BigDecimal.valueOf(quantity));
    }
}
