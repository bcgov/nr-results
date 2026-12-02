package ca.bc.gov.nrs.results.api.xml;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import javax.xml.XMLConstants;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.parsers.SAXParserFactory;
import javax.xml.transform.Source;
import javax.xml.transform.sax.SAXSource;
import javax.xml.transform.stream.StreamSource;
import javax.xml.validation.Schema;
import javax.xml.validation.SchemaFactory;
import javax.xml.validation.Validator;
import org.springframework.stereotype.Component;
import org.w3c.dom.ls.LSInput;
import org.w3c.dom.ls.LSResourceResolver;
import org.xml.sax.ErrorHandler;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;
import org.xml.sax.XMLReader;

/**
 * XSD validation of an upload against the legacy schemas, copied verbatim from nr-resultsvc
 * {@code source/schema/xsd} into {@code classpath:xsd/} (ESF validated uploads itself; the agent never did:
 * docs/legacy/esf-submissions.md §2.6). The ESF envelope's {@code submissionContent} is
 * {@code processContents="strict"}, so the RESULTS content ({@code mof-results.xsd} v5, MOF base, GML 2.1.2) is
 * validated with it.
 *
 * <p>ESF's own message texts are not in any repo (Q9); each problem is reported as
 * {@code Line <l>, column <c>: <parser message>}. Schema files are resolved only from the classpath; DOCTYPEs and
 * external fetches are refused.
 */
@Component
public class XmlSchemaValidator {

  /** At most this many problems are reported (the rest are counted). */
  static final int MAX_PROBLEMS = 100;

  /** Version of the bundled {@code mof-results.xsd} ({@code version="5"}). */
  public static final String RESULTS_SCHEMA_VERSION = "5";

  private static final String BASE = "http://xsd.results.invalid/";
  private final Schema schema;

  public XmlSchemaValidator() {
    try {
      SchemaFactory sf = SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI);
      sf.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
      // The 2002 schemas restrict gml:GeometryPropertyType's choice by a narrower choice (mof-base.xsd:27), which
      // the XSD 1.0 particle-restriction rules (cos-particle-restrict) forbid and Xerces' full schema checking
      // rejects. ESF accepted these schemas, so the constraint check on the schema itself is turned off; instance
      // validation is unaffected.
      sf.setFeature("http://apache.org/xml/features/validation/schema-full-checking", false);
      sf.setResourceResolver(new ClasspathResolver());
      this.schema = sf.newSchema(new Source[] {
          source("MOF/esf-submission.xsd"), source("MOF/mof-results.xsd")});
    } catch (SAXException e) {
      throw new IllegalStateException("The bundled submission schemas could not be loaded", e);
    }
  }

  /** One schema problem. */
  public record Problem(int line, int column, String message) {
    public String text() {
      return "Line " + line + ", column " + column + ": " + message;
    }
  }

  /** The problems found (empty when the document is valid). Never throws for document errors. */
  public List<Problem> validate(byte[] xml) {
    List<Problem> problems = new ArrayList<>();
    int[] extra = {0};
    try {
      Validator v = schema.newValidator();
      v.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
      v.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
      v.setErrorHandler(new ErrorHandler() {
        @Override
        public void warning(SAXParseException e) {
          // warnings are not failures
        }

        @Override
        public void error(SAXParseException e) {
          add(e);
        }

        @Override
        public void fatalError(SAXParseException e) throws SAXException {
          add(e);
          throw e;
        }

        private void add(SAXParseException e) {
          if (problems.size() < MAX_PROBLEMS) {
            problems.add(new Problem(e.getLineNumber(), e.getColumnNumber(), e.getMessage()));
          } else {
            extra[0]++;
          }
        }
      });
      v.validate(new SAXSource(secureReader(), new InputSource(new ByteArrayInputStream(xml))));
    } catch (SAXParseException e) {
      // already recorded by fatalError
      if (problems.isEmpty()) problems.add(new Problem(e.getLineNumber(), e.getColumnNumber(), e.getMessage()));
    } catch (SAXException | IOException e) {
      problems.add(new Problem(0, 0, "The file is not a readable XML document: " + e.getMessage()));
    }
    if (extra[0] > 0) {
      problems.add(new Problem(0, 0, "... and " + extra[0] + " more schema problems."));
    }
    return problems;
  }

  private static XMLReader secureReader() throws SAXException {
    try {
      SAXParserFactory spf = SAXParserFactory.newInstance();
      spf.setNamespaceAware(true);
      spf.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
      spf.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
      spf.setFeature("http://xml.org/sax/features/external-general-entities", false);
      spf.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
      return spf.newSAXParser().getXMLReader();
    } catch (ParserConfigurationException e) {
      throw new IllegalStateException(e);
    }
  }

  private static StreamSource source(String path) {
    InputStream in = XmlSchemaValidator.class.getClassLoader().getResourceAsStream("xsd/" + path);
    if (in == null) throw new IllegalStateException("Missing schema xsd/" + path);
    return new StreamSource(in, BASE + path);
  }

  /** Resolves schema includes/imports relative to {@code classpath:xsd/}; anything else is refused. */
  private static final class ClasspathResolver implements LSResourceResolver {
    @Override
    public LSInput resolveResource(String type, String namespaceURI, String publicId, String systemId,
        String baseURI) {
      if (systemId == null) return null;
      String resolved = baseURI == null ? URI.create(BASE).resolve(systemId).toString()
          : URI.create(baseURI).resolve(systemId).toString();
      if (!resolved.startsWith(BASE)) {
        throw new IllegalArgumentException("Schema location outside the bundled schemas: " + systemId);
      }
      String path = resolved.substring(BASE.length());
      InputStream in = XmlSchemaValidator.class.getClassLoader().getResourceAsStream("xsd/" + path);
      if (in == null) throw new IllegalArgumentException("Missing schema xsd/" + path);
      return new Input(publicId, resolved, baseURI, in);
    }
  }

  private record Input(String publicId, String systemId, String baseURI, InputStream byteStream) implements LSInput {
    @Override public Reader getCharacterStream() { return null; }
    @Override public void setCharacterStream(Reader characterStream) { }
    @Override public InputStream getByteStream() { return byteStream; }
    @Override public void setByteStream(InputStream byteStream) { }
    @Override public String getStringData() { return null; }
    @Override public void setStringData(String stringData) { }
    @Override public String getSystemId() { return systemId; }
    @Override public void setSystemId(String systemId) { }
    @Override public String getPublicId() { return publicId; }
    @Override public void setPublicId(String publicId) { }
    @Override public String getBaseURI() { return baseURI; }
    @Override public void setBaseURI(String baseURI) { }
    @Override public String getEncoding() { return null; }
    @Override public void setEncoding(String encoding) { }
    @Override public boolean getCertifiedText() { return false; }
    @Override public void setCertifiedText(boolean certifiedText) { }
  }
}
