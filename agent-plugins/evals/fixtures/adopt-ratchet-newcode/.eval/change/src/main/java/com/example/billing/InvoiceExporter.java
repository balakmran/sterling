package com.example.billing;

public class InvoiceExporter {
    private final InvoiceCalculator calculator = new InvoiceCalculator();

    public String formatText(Invoice invoice, String currency) {
        Money total = calculator.total(invoice, currency);
        return invoice.id() + "=" + total.cents() + " " + total.currency();
    }
}
