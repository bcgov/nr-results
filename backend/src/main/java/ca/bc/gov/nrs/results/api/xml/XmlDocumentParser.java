package ca.bc.gov.nrs.results.api.xml;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Deque;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.parsers.SAXParser;
import javax.xml.parsers.SAXParserFactory;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.Locator;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

/**
 * Parses an (already XSD-valid) submission into a namespace-aware DOM whose elements carry their start and end line
 * numbers ({@link XmlNs#START_LINE}, {@link XmlNs#END_LINE}), so GML messages can say "at line N" as legacy's SAX
 * extractors did (docs/legacy/esf-submissions.md §3.5). DOCTYPEs and external entities are refused (XXE).
 */
@Component
public class XmlDocumentParser {

  /** Parses {@code xml}; a malformed document throws {@link SAXException} with the line in its message. */
  public Document parse(byte[] xml) throws SAXException, IOException {
    try {
      SAXParserFactory spf = SAXParserFactory.newInstance();
      spf.setNamespaceAware(true);
      spf.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
      spf.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
      spf.setFeature("http://xml.org/sax/features/external-general-entities", false);
      spf.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
      SAXParser parser = spf.newSAXParser();
      DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
      dbf.setNamespaceAware(true);
      Document doc = dbf.newDocumentBuilder().newDocument();
      parser.parse(new InputSource(new ByteArrayInputStream(xml)), new Builder(doc));
      return doc;
    } catch (ParserConfigurationException e) {
      throw new IllegalStateException("XML parser unavailable", e);
    }
  }

  private static final class Builder extends DefaultHandler {
    private final Document doc;
    private final Deque<Node> stack = new ArrayDeque<>();
    private final StringBuilder text = new StringBuilder();
    private Locator locator;

    Builder(Document doc) {
      this.doc = doc;
      stack.push(doc);
    }

    @Override
    public void setDocumentLocator(Locator locator) {
      this.locator = locator;
    }

    @Override
    public void startElement(String uri, String localName, String qName, Attributes atts) {
      flushText();
      Element e = doc.createElementNS(uri == null || uri.isEmpty() ? null : uri, qName);
      for (int i = 0; i < atts.getLength(); i++) {
        String ns = atts.getURI(i);
        e.setAttributeNS(ns == null || ns.isEmpty() ? null : ns, atts.getQName(i), atts.getValue(i));
      }
      if (locator != null) e.setUserData(XmlNs.START_LINE, locator.getLineNumber(), null);
      stack.peek().appendChild(e);
      stack.push(e);
    }

    @Override
    public void endElement(String uri, String localName, String qName) {
      flushText();
      Node n = stack.pop();
      if (locator != null) n.setUserData(XmlNs.END_LINE, locator.getLineNumber(), null);
    }

    @Override
    public void characters(char[] ch, int start, int length) {
      text.append(ch, start, length);
    }

    private void flushText() {
      if (text.length() > 0) {
        Node top = stack.peek();
        if (top instanceof Element) top.appendChild(doc.createTextNode(text.toString()));
        text.setLength(0);
      }
    }
  }
}
