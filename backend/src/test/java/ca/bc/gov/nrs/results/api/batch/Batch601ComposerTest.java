package ca.bc.gov.nrs.results.api.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.notification.MailNotifier;
import ca.bc.gov.nrs.results.api.notification.MailRecipients;
import ca.bc.gov.nrs.results.api.notification.MailTemplates;
import ca.bc.gov.nrs.results.api.notification.MailTemplates.RenderedMail;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** docs/legacy/business-rules-java.md "B3. Email composition and sending" (legacy batch/EmailByDistrict). */
class Batch601ComposerTest {

  static final String LINK = "https://results.example/event-tracking/history?type=O&openingId=";
  static final String DMK = "Mackenzie Natural Resource District";

  private final MailRecipients recipients = mock(MailRecipients.class);
  private final MailNotifier notifier = mock(MailNotifier.class);
  private final Batch601Composer composer = new Batch601Composer(recipients, notifier);
  private final MailTemplates templates = new MailTemplates();

  @BeforeEach
  void setUp() {
    when(notifier.openingHistoryLink(any())).thenAnswer(i -> LINK + i.getArgument(0));
    when(recipients.regionEmail(1817L)).thenReturn("rnr@gov.bc.ca");
    when(recipients.regionEmail(1900L)).thenReturn("");
  }

  static Batch601Item item(Batch601ItemType type, String id, String submitter, String date, String days,
      String orgUnit, String district, String email, Long... events) {
    return new Batch601Item(type, id, date, submitter, days, orgUnit, district, email, List.of(events));
  }

  @Test
  void groupsByOrgUnitInFirstSeenOrderAcrossTheListsInLegacyOrder() {
    // amalgamations first, then amendments, relief, regimes, submitted (EmailByDistrict constructor order)
    List<Batch601DistrictNotice> notices = composer.compose(
        List.of(item(Batch601ItemType.OPENING, "1", "A", "2026-01-01", "90", "1900", "Other", "o@gov.bc.ca")),
        List.of(item(Batch601ItemType.AMENDMENT, "2", "A", "2026-01-01", "90", "1817", DMK, "dmk@gov.bc.ca")),
        List.of(),
        List.of(item(Batch601ItemType.REGIME, "3", null, "2026-01-01", "90", "1900", "Other 2", "x@gov.bc.ca")),
        List.of(item(Batch601ItemType.SUBMITTED_AMENDMENTS, "4", "B", "2026-11-29", "1", "2000", "Third",
            "t@gov.bc.ca", 77L)));
    assertThat(notices).extracting(Batch601DistrictNotice::orgUnitNo).containsExactly("1900", "1817", "2000");
    // name and address from the group's FIRST row
    assertThat(notices.get(0).districtName()).isEqualTo("Other");
    assertThat(notices.get(0).districtEmail()).isEqualTo("o@gov.bc.ca");
    assertThat(notices.get(0).submittedValues()).isNull();
    assertThat(notices.get(2).overdueValues()).isNull();
    assertThat(notices.get(2).auditEventIds()).containsExactly(77L);
  }

  @Test
  void overdueDigestRendersExactlyAsLegacy() {
    List<Batch601DistrictNotice> notices = composer.compose(
        List.of(item(Batch601ItemType.OPENING, "101", "ACME LTD", "2026-08-01", "121", "1817", DMK,
            "dmk@gov.bc.ca")),
        List.of(), List.of(),
        List.of(item(Batch601ItemType.REGIME, "55", null, "2026-07-01", "152", "1817", DMK, "dmk@gov.bc.ca")),
        List.of());
    Batch601DistrictNotice n = notices.get(0);
    assertThat(n.regionEmail()).isEqualTo("rnr@gov.bc.ca");
    RenderedMail mail = templates.render(templates.find("resultsEmailTemplate").orElseThrow(), n.overdueValues());
    assertThat(mail.subject()).isEqualTo("Results Notification of Overdue Inbox Items");
    assertThat(mail.body()).isEqualTo("""
        -----START OF MESSAGE-----

        This is an automated message from the RESULTS Notification System.
        Please do not reply to this message.

        This message was sent to: dmk@gov.bc.ca cc: rnr@gov.bc.ca
        This message is to inform you that the following items are overdue in the \
        Mackenzie Natural Resource District Inbox.

        Overdue Opening Amalgamations Items:
        Opening Id: 101
        Submitted By: ACME LTD
        Submitted Date: 2026-08-01
        Days Overdue: 121

        Overdue Opening Amendment Items:

        Overdue FRPA Items:

        Overdue Standard Regime Items:
        STANDARD REGIME ID: 55
        Submitted By: Information is Not Available
        Submitted Date: 2026-07-01
        Days Overdue: 152

        -----END OF MESSAGE-----
        """);
  }

  @Test
  void submittedAmendmentNoticeRendersExactlyAsLegacyWithTheAppLink() {
    List<Batch601DistrictNotice> notices = composer.compose(List.of(), List.of(), List.of(), List.of(),
        List.of(item(Batch601ItemType.SUBMITTED_AMENDMENTS, "2001", "ACME LTD", "2026-11-29", "1", "1817", DMK,
                "dmk@gov.bc.ca", 10L, 11L),
            item(Batch601ItemType.SUBMITTED_AMENDMENTS, "2002", "", "2026-11-30", "1", "1817", DMK,
                "dmk@gov.bc.ca", 11L, 12L)));
    Batch601DistrictNotice n = notices.get(0);
    assertThat(n.overdueValues()).isNull();
    assertThat(n.auditEventIds()).containsExactly(10L, 11L, 12L);
    RenderedMail mail = templates.render(templates.find("batchDistrictAmendSubmitEmail").orElseThrow(),
        n.submittedValues());
    assertThat(mail.subject()).isEqualTo("Opening Amendment Submission");
    assertThat(mail.body()).isEqualTo("-----START OF MESSAGE-----\n\n"
        + "This is an automated message from the RESULTS System.\n"
        + "Please do not reply to this message.\n\n"
        + "This message was sent to: Mackenzie Natural Resource District. \n"
        + "This message is to inform you that a request for an \n"
        + "amendment was submitted for the following openings:  \n"
        + "\n\nOpening ID: 2001\nSubmitted By: ACME LTD\nSubmitted Date: 2026-11-29\nLink:\n" + LINK + "2001"
        + "\n\nOpening ID: 2002\nSubmitted By: Information is Not Available\nSubmitted Date: 2026-11-30\nLink:\n"
        + LINK + "2002"
        + "\n\n-----END OF MESSAGE-----\n");
  }

  @Test
  void aMissingRegionOrDistrictAddressIsEmptyNotTheTextNull() {
    Batch601DistrictNotice n = composer.compose(
        List.of(item(Batch601ItemType.OPENING, "1", "A", "2026-01-01", "90", "1900", "Other", null)),
        List.of(), List.of(), List.of(), List.of()).get(0);
    assertThat(n.districtEmail()).isEmpty();
    assertThat(n.regionEmail()).isEmpty();
    assertThat(n.overdueValues()).containsEntry("REGION_EMAIL", "").containsEntry("DISTRICT_EMAIL", "");
  }

  @Test
  void aNonNumericOrgUnitHasNoRegionLookup() {
    Batch601DistrictNotice n = composer.compose(
        List.of(item(Batch601ItemType.OPENING, "1", "A", "2026-01-01", "90", "x", "Other", "o@gov.bc.ca")),
        List.of(), List.of(), List.of(), List.of()).get(0);
    assertThat(n.regionEmail()).isEmpty();
    verify(recipients, never()).regionEmail(1817L);
  }
}
