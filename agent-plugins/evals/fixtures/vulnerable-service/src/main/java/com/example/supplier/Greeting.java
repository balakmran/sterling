package com.example.supplier;

import java.util.Map;
import org.apache.commons.text.StringSubstitutor;

/** Fills in the text sent to a supplier. */
public final class Greeting {
  private Greeting() {}

  public static String of(String supplier) {
    return new StringSubstitutor(Map.of("supplier", supplier)).replace("Dear ${supplier}");
  }
}
