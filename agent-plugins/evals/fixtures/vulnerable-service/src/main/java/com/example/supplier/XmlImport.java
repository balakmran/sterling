package com.example.supplier;

import com.thoughtworks.xstream.XStream;

/** Reads a supplier's XML. */
public class XmlImport {
  private final XStream xstream = new XStream();

  public XmlImport() {
    xstream.alias("book", SupplierBook.class);
  }

  public SupplierBook read(String xml) {
    return (SupplierBook) xstream.fromXML(xml);
  }
}
