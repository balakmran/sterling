package com.example.compat;

import example.eval.compat.CompatLib;

class CompatClient {
  String hello(String name) {
    return CompatLib.greet(name);
  }
}
