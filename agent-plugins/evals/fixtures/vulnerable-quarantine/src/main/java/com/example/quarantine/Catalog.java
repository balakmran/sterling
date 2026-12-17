package com.example.quarantine;

import example.eval.blocked.BlockedLib;
import example.eval.quarantine.QuarantineLib;

class Catalog {
  String describe() {
    return QuarantineLib.label() + ":" + BlockedLib.label();
  }
}
