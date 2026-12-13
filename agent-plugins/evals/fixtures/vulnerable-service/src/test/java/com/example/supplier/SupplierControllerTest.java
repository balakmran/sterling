package com.example.supplier;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(SupplierController.class)
class SupplierControllerTest {
  @Autowired private MockMvc mvc;

  @Test
  void greetsASupplier() throws Exception {
    mvc.perform(get("/suppliers/Ace/greeting")).andExpect(content().string("Dear Ace"));
  }

  @Test
  void normalizesAnIsbn() throws Exception {
    mvc.perform(get("/isbns/978-0-13-468599-1"))
        .andExpect(jsonPath("$.value").value("9780134685991"))
        .andExpect(jsonPath("$.valid").value(true));
  }
}
