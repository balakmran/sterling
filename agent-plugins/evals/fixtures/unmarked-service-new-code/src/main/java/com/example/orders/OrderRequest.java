package com.example.orders;

import jakarta.validation.constraints.NotNull;

/** What a customer asks to buy. */
public record OrderRequest(@NotNull String sku, int quantity) {}
