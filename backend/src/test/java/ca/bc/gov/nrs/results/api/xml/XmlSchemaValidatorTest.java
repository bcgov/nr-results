package ca.bc.gov.nrs.results.api.xml;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

/** XSD acceptance and rejection against the legacy schemas (esf-submissions.md §2, §2.6). */
class XmlSchemaValidatorTest {

  static final XmlSchemaValidator VALIDATOR = new XmlSchemaValidator();

  static byte[] sample(String name) throws IOException {
    try (InputStream in = XmlSchemaValidatorTest.class.getResourceAsStream("/xml-submission/" + name)) {
      return in.readAllBytes();
    }
  }

  static byte[] variant(String from, String to) throws IOException {
    return new String(sample("valid-full.xml"), StandardCharsets.UTF_8).replace(from, to)
        .getBytes(StandardCharsets.UTF_8);
  }

  @Test
  void theFullSampleIsValid() throws IOException {
    assertThat(VALIDATOR.validate(sample("valid-full.xml"))).isEmpty();
  }

  @Test
  void aMissingRequiredElementIsReportedWithItsLine() throws IOException {
    List<XmlSchemaValidator.Problem> p =
        VALIDATOR.validate(variant("<rst:actionCode>I</rst:actionCode>\n              <rst:tenureProperty>",
            "<rst:tenureProperty>"));
    assertThat(p).isNotEmpty();
    assertThat(p.get(0).line()).isGreaterThan(50);
    assertThat(p.get(0).text()).startsWith("Line ").contains("column").contains("actionCode");
  }

  @Test
  void aBadEnumerationAndPatternAreRejected() throws IOException {
    assertThat(VALIDATOR.validate(variant("<rst:actionCode>I</rst:actionCode>\n            </rst:Disturbance>",
        "<rst:actionCode>X</rst:actionCode>\n            </rst:Disturbance>"))).isNotEmpty();
    assertThat(VALIDATOR.validate(variant("<esf:telephoneNumber>2505551234</esf:telephoneNumber>",
        "<esf:telephoneNumber>250-555</esf:telephoneNumber>"))).isNotEmpty();
  }

  @Test
  void contentInAnotherNamespaceIsRejected() throws IOException {
    String other = "<esf:submissionContent><x:Other xmlns:x=\"urn:x\"/></esf:submissionContent>";
    String xml = new String(sample("valid-full.xml"), StandardCharsets.UTF_8)
        .replaceAll("(?s)<esf:submissionContent>.*</esf:submissionContent>", other);
    assertThat(VALIDATOR.validate(xml.getBytes(StandardCharsets.UTF_8))).isNotEmpty();
  }

  @Test
  void malformedAndDoctypeDocumentsAreRejected() {
    assertThat(VALIDATOR.validate("<a><b></a>".getBytes(StandardCharsets.UTF_8))).isNotEmpty();
    String xxe = "<?xml version=\"1.0\"?><!DOCTYPE a [<!ENTITY x SYSTEM \"file:///etc/passwd\">]><a>&x;</a>";
    assertThat(VALIDATOR.validate(xxe.getBytes(StandardCharsets.UTF_8))).isNotEmpty();
  }

  @Test
  void aMultiPolygonNeedsItsSrsName() throws IOException {
    assertThat(VALIDATOR.validate(variant("<gml:MultiPolygon srsName=\"EPSG:42102\">", "<gml:MultiPolygon>")))
        .isNotEmpty();
  }
}
