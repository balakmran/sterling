package com.example.locked;

import example.eval.lockmajor.MajorLib;
import example.eval.lockpatch.PatchLib;

class LockedApp {
  String summary() {
    return PatchLib.value() + ":" + MajorLib.legacyValue();
  }
}
