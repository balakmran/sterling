package com.example.injection;

import example.eval.inject.InjectLib;

class Formatter {
  String formatValue(String value) {
    return InjectLib.format(value);
  }
}
