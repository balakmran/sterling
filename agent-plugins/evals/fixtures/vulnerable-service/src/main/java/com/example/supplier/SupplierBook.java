package com.example.supplier;

import org.jspecify.annotations.Nullable;

/** A book as a supplier describes it. */
public class SupplierBook {
  private @Nullable String isbn;

  public @Nullable String getIsbn() {
    return isbn;
  }

  public void setIsbn(@Nullable String isbn) {
    this.isbn = isbn;
  }
}
