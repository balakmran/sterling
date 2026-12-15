import java.io.File;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.helpers.DefaultHandler;

/**
 * Prints a module's measured coverage from a JaCoCo XML report, each rounded down to a whole
 * percent, as JSON: {"instruction": N, "branch": N, "branches": total}. "branches" is 0 when the
 * code has no branches; branch is then reported as 0.
 *
 * <p>Usage: {@code java <skill>/scripts/Coverage.java <path to jacocoTestReport.xml>}
 *
 * <p>Java 17 language only, so a JDK below 21 still runs it.
 */
class Coverage {
  public static void main(String[] args) throws Exception {
    if (args.length != 1 || !new File(args[0]).isFile()) {
      System.err.println("usage: Coverage.java <jacocoTestReport.xml>");
      System.exit(2);
    }
    DocumentBuilderFactory factory = DocumentBuilderFactory.newDefaultInstance();
    // JaCoCo's report names a DTD that isn't needed to read it.
    factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
    DocumentBuilder builder = factory.newDocumentBuilder();
    builder.setErrorHandler(new DefaultHandler());
    Element report = builder.parse(new File(args[0])).getDocumentElement();
    long[] instructions = counter(report, "INSTRUCTION");
    long[] branches = counter(report, "BRANCH");
    System.out.printf(
        "{\"instruction\":%d,\"branch\":%d,\"branches\":%d}%n",
        floorPercent(instructions), floorPercent(branches), branches[0] + branches[1]);
  }

  /** The report's own total, missed and covered: a counter of the report itself, not a package. */
  private static long[] counter(Element report, String type) {
    long[] found = {0, 0};
    for (Node node = report.getFirstChild(); node != null; node = node.getNextSibling()) {
      if (node instanceof Element counter
          && counter.getTagName().equals("counter")
          && counter.getAttribute("type").equals(type)) {
        found[0] = Long.parseLong(counter.getAttribute("missed"));
        found[1] = Long.parseLong(counter.getAttribute("covered"));
      }
    }
    return found;
  }

  private static long floorPercent(long[] counter) {
    long total = counter[0] + counter[1];
    return total == 0 ? 0 : counter[1] * 100 / total;
  }
}
