package com.example.billing;

public class InvoiceCalculator {
    public Money total(Invoice invoice, String currency) {
        Money sum = new Money(0, currency);
        for (LineItem item : invoice.items()) {
            sum = sum.add(item.subtotal());
        }
        return sum;
    }
}
