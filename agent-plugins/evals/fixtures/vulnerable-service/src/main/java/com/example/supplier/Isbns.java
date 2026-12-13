package com.example.supplier;

import org.apache.commons.lang.StringUtils;

/** Cleans up the ISBNs suppliers send. */
public final class Isbns {
  private Isbns() {}

  public static String normalize(String isbn) {
    return StringUtils.remove(isbn, '-');
  }

  /** Whether the check digit of a normalized 13-digit ISBN is right. */
  public static boolean isValid(String isbn) {
    if (isbn.length() != 13) {
      return false;
    }
    int sum = 0;
    for (int i = 0; i < 13; i++) {
      sum += Character.digit(isbn.charAt(i), 10) * (i % 2 == 0 ? 1 : 3);
    }
    return sum % 10 == 0;
  }
}
