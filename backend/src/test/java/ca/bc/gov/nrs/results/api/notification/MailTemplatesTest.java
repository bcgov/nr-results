package ca.bc.gov.nrs.results.api.notification;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.notification.MailTemplates.MailTemplate;
import ca.bc.gov.nrs.results.api.notification.MailTemplates.RenderedMail;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class MailTemplatesTest {

  private final MailTemplates templates = new MailTemplates();

  @ParameterizedTest
  @ValueSource(strings = {"addressNotFound", "districtAmalgSubmitEmail", "districtAmendSubmitEmail",
      "districtFrpaSubmitEmail", "fprFrpaDecisionEmail", "hqFrpaDecisionEmail", "hqFrpaDeleteEmail",
      "hqFrpaSubmitEmail", "hqOpeningRemovalEmail", "illrOpeningRemovalEmail", "licenseeAmalgDecisionEmail",
      "licenseeAmalgSubmitEmail", "licenseeAmendDecisionEmail", "licenseeAmendSubmitEmail",
      "licenseeFrpaDecisionEmail", "licenseeFrpaSubmitEmail", "licenseeOpeningRemovalEmail",
      "standardsProposalEmail", "batchDistrictAmendSubmitEmail", "resultsEmailTemplate"})
  void everyLegacyTemplateIsOnTheClasspath(String name) {
    assertThat(templates.find(name)).isPresent();
    assertThat(templates.find(name + ".txt")).isPresent();
  }

  @Test
  void unknownOrUnsafeNamesAreNotFound() {
    assertThat(templates.find("nope")).isEmpty();
    assertThat(templates.find("../application")).isEmpty();
    assertThat(templates.find(null)).isEmpty();
  }

  @Test
  void subjectIsTheRestOfTheSubjectLineAndBodyEverythingAfterBody() {
    MailTemplate t = templates.find("hqOpeningRemovalEmail").orElseThrow();
    assertThat(t.subject()).isEqualTo("Opening Retired");
    assertThat(t.body()).startsWith("\n-----START OF MESSAGE-----\n\nThis is an automated message");
    // the reader adds \n after the last line even though the file has none
    assertThat(t.body()).endsWith("-----END OF MESSAGE-----\n");
  }

  @Test
  void standardsProposalSubjectKeepsItsLeadingSpace() {
    assertThat(templates.find("standardsProposalEmail").orElseThrow().subject())
        .isEqualTo(" Standards Proposal Decision");
  }

  @Test
  void batchTemplatesUseTheHardCodedSubjectsAndTheWholeFile() {
    MailTemplate t = templates.find("resultsEmailTemplate").orElseThrow();
    assertThat(t.subject()).isEqualTo("Results Notification of Overdue Inbox Items");
    assertThat(t.body()).startsWith("-----START OF MESSAGE-----\n");
    assertThat(templates.find("batchDistrictAmendSubmitEmail").orElseThrow().subject())
        .isEqualTo("Opening Amendment Submission");
  }

  @Test
  void parseMirrorsCommonsLangWhenMarkersAreMissing() {
    MailTemplate t = MailTemplates.parse("x", "no markers\r\n");
    assertThat(t.subject()).isEmpty();
    assertThat(t.body()).isEmpty();
  }

  @Test
  void renderReplacesEveryOccurrenceAndLeavesUnknownPlaceholders() {
    MailTemplate t = new MailTemplate("x", "S ${OPENING_ID}", "a ${OPENING_ID} b ${OPENING_ID} ${UNKNOWN} ${CUTTING-PERMIT}");
    Map<String, String> v = new LinkedHashMap<>();
    v.put("OPENING_ID", "42");
    v.put("${CUTTING-PERMIT}", "CP1");
    RenderedMail r = templates.render(t, v);
    assertThat(r.body()).isEqualTo("a 42 b 42 ${UNKNOWN} CP1");
    assertThat(r.subject()).isEqualTo("S ${OPENING_ID}"); // legacy never substituted the subject
  }

  @Test
  void renderIsSinglePassAndNullIsBlank() {
    MailTemplate t = new MailTemplate("x", "", "${A}|${B}|${C}");
    Map<String, String> v = new java.util.HashMap<>();
    v.put("A", "${A}$1\\");
    v.put("B", "${C}");
    v.put("C", null);
    assertThat(templates.render(t, v).body()).isEqualTo("${A}$1\\|${C}|");
  }

  @Test
  void renderedRetireEmailMatchesLegacyText() {
    MailTemplate t = templates.find("licenseeOpeningRemovalEmail.txt").orElseThrow();
    RenderedMail r = templates.render(t, Map.of("TO_RECIPIENT", "Jane Smith", "OPENING_ID", "42", "DATE",
        "2026-11-30", "LICENSE", "A12345", "CUTTING-PERMIT", "1", "BLOCK", "B1"));
    assertThat(r.body()).isEqualTo("\n-----START OF MESSAGE-----\n\n"
        + "This is an automated message from the RESULTS System.\nPlease do not reply to this message.\n\n"
        + "This message was sent to: Jane Smith \n"
        + "This message is to inform you that the opening 42\nhas been retired as of 2026-11-30.\n\n"
        + "License: A12345\nCP: 1\nBLOCK: B1\n\n-----END OF MESSAGE-----\n");
  }
}
