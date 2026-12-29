package com.example.orders;

import com.example.catalog.Catalog;
import com.example.catalog.Product;
import javax.annotation.Nullable;

/** Describes orders against the catalog. */
public final class OrderService {
  private final Catalog catalog;

  public OrderService(Catalog catalog) {
    this.catalog = catalog;
  }

  /** A line for the order, such as "2 x Widget (blue)". */
  public String describe(OrderRequest request, @Nullable String note) {
    String line = label(request.quantity(), catalog.find(request.sku()));
    if (note == null) {
      return line;
    }
    return line + " (" + note + ")";
  }

  private static String label(int quantity, Product product) {
    if (quantity <= 0) {
      return "nothing";
    }
    return quantity + " x " + product.name();
  }

  /** The product's name, or "unknown" when the catalog doesn't have it. */
  public String nameOf(String sku) {
    Product product = catalog.find(sku);
    return product == null ? "unknown" : product.name();
  }
}
