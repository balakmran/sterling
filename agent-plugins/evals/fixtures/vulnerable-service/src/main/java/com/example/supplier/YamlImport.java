package com.example.supplier;

import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.Constructor;

/** Reads a supplier's YAML. */
public class YamlImport {
  public SupplierBook read(String yaml) {
    return new Yaml(new Constructor(SupplierBook.class)).load(yaml);
  }
}
