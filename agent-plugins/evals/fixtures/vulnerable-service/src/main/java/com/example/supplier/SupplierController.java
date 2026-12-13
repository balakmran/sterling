package com.example.supplier;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** What suppliers can ask for. */
@RestController
public class SupplierController {
  @GetMapping("/suppliers/{name}/greeting")
  public String greeting(@PathVariable("name") String name) {
    return Greeting.of(name);
  }

  @GetMapping("/isbns/{isbn}")
  public Isbn isbn(@PathVariable("isbn") String isbn) {
    String normalized = Isbns.normalize(isbn);
    return new Isbn(normalized, Isbns.isValid(normalized));
  }

  /** An ISBN without its hyphens, and whether its check digit is right. */
  public record Isbn(String value, boolean valid) {}
}
