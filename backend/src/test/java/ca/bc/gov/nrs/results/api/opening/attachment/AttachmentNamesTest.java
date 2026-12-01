package ca.bc.gov.nrs.results.api.opening.attachment;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/** Results401AttachmentsAction.handleSave name and MIME code derivation (:278-307), register U2. */
class AttachmentNamesTest {

  @Test
  void shortNamesAreKept() {
    assertThat(AttachmentNames.legacy401Name("site plan.pdf")).isEqualTo("site plan.pdf");
  }

  @Test
  void longNamesAreCutTo50KeepingTheExtension() {
    String n = AttachmentNames.legacy401Name("a".repeat(60) + ".docx");
    assertThat(n).hasSize(50).endsWith(".docx").startsWith("a".repeat(45));
  }

  @Test
  void accentedNamesAreCutTo50Bytes() {
    String n = AttachmentNames.legacy401Name("é".repeat(40) + ".pdf");
    assertThat(n.getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(50);
    assertThat(n).endsWith(".pdf").isEqualTo("é".repeat(23) + ".pdf");
  }

  @Test
  void aLongNameWithoutADotIsCutInsteadOfFailingTheInsert() {
    assertThat(AttachmentNames.legacy401Name("x".repeat(70))).hasSize(50);
  }

  @Test
  void theMimeCodeIsTheTextAfterTheLastDot() {
    assertThat(AttachmentNames.extension("a.b.PDF")).isEqualTo("PDF");
    assertThat(AttachmentNames.extension("README")).isEmpty();
  }

  @Test
  void sizesAreShownInKbAsThePreS3Package() {
    assertThat(AttachmentFileSizes.kb(0)).isEqualTo("0.00");
    assertThat(AttachmentFileSizes.kb(1536)).isEqualTo("1.50");
    assertThat(AttachmentFileSizes.kb(4L * 1024 * 1024)).isEqualTo("4,096.00");
    assertThat(AttachmentFileSizes.kb(5)).isEqualTo("0.00");
    assertThat(AttachmentFileSizes.kb(6)).isEqualTo("0.01");
  }
}
