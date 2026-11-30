package com.example.billing;

import java.time.LocalDate;

public class PaymentTerms {
    private final int days;

    public PaymentTerms(int days) {
        this.days = days;
    }

    public LocalDate dueDate(LocalDate issued) {
        return issued.plusDays(days);
    }
}
