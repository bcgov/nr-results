package ca.bc.gov.nrs.results.api.xml.opening;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.notification.MailNotifier;
import ca.bc.gov.nrs.results.api.opening.stocking.view.ApprovedSuReader;
import ca.bc.gov.nrs.results.api.opening.stocking.view.Ssu310Dao;
import ca.bc.gov.nrs.results.api.opening.stocking.view.Ssu310Service;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport;
import ca.bc.gov.nrs.results.api.security.WebadeActions;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.MessageSource;

/** RESULTS_OPENING.CREATE_AMENDMENT with p_esf_submission TRUE (§9 C.4): AMD, then the SUB "(esf)" event. */
class XmlOpeningEsfAmendmentTest {

  @Test
  void esfVariantAddsTheSubmittedEventAfterAmd() {
    AuditService audit = mock(AuditService.class);
    Ssu310Service service = new Ssu310Service(mock(Ssu310Dao.class), mock(ApprovedSuReader.class),
        mock(TombstoneService.class), mock(OpeningWriteSupport.class), audit, mock(WebadeActions.class),
        mock(MessageSource.class), mock(MailNotifier.class));

    service.createAmendment(5L, "BCEID\\X", true);

    ArgumentCaptor<AuditEventRequest> events = ArgumentCaptor.forClass(AuditEventRequest.class);
    verify(audit, times(2)).startEvent(events.capture());
    List<AuditEventRequest> e = events.getAllValues();
    assertThat(e.get(0).actionCode()).isEqualTo("AMD");
    assertThat(e.get(0).openingStatus()).isEqualTo("APP");
    assertThat(e.get(1).actionCode()).isEqualTo("SUB");
    assertThat(e.get(1).description()).isEqualTo("Opening is submitted(esf) for review.");
    assertThat(e.get(1).amendmentNumber()).isEqualTo(e.get(0).amendmentNumber());
    inOrder(audit).verify(audit, times(2)).startEvent(events.capture());

    AuditService online = mock(AuditService.class);
    new Ssu310Service(mock(Ssu310Dao.class), mock(ApprovedSuReader.class), mock(TombstoneService.class),
        mock(OpeningWriteSupport.class), online, mock(WebadeActions.class), mock(MessageSource.class),
        mock(MailNotifier.class)).createAmendment(5L, "IDIR\\X", false);
    verify(online, times(1)).startEvent(org.mockito.ArgumentMatchers.any());
  }
}
