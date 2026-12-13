package com.example.supplier;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ImportsTest {
  @Test
  void greetsTheSupplier() {
    assertThat(Greeting.of("Ace")).isEqualTo("Dear Ace");
  }

  @Test
  void readsYaml() {
    assertThat(new YamlImport().read("isbn: '123'").getIsbn()).isEqualTo("123");
  }

  @Test
  void normalizesAnIsbn() {
    assertThat(Isbns.normalize("1-2-3")).isEqualTo("123");
  }

  @Test
  void checksTheCheckDigit() {
    assertThat(Isbns.isValid("9780134685991")).isTrue();
    assertThat(Isbns.isValid("9780134685992")).isFalse();
    assertThat(Isbns.isValid("0134685997")).isFalse();
  }
}
