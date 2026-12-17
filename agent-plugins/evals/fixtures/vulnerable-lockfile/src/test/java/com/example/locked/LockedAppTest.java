package com.example.locked;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class LockedAppTest {
  @Test
  void buildsSummary() {
    assertThat(new LockedApp().summary()).isEqualTo("patch:legacy");
  }
}
