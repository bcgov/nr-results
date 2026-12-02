package ca.bc.gov.nrs.results.api.opening.amalgamation.request;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.amalgamation.AmalgamationDao;
import ca.bc.gov.nrs.results.api.opening.amalgamation.request.Amg345Dao.Facts;
import ca.bc.gov.nrs.results.api.opening.amalgamation.request.Amg345Views.Candidate;
import ca.bc.gov.nrs.results.api.opening.amalgamation.request.Amg345Views.Opening;
import ca.bc.gov.nrs.results.api.opening.amalgamation.request.Amg345Views.SelectionRequest;
import ca.bc.gov.nrs.results.api.opening.amalgamation.request.Amg345Views.SubmitRequest;
import ca.bc.gov.nrs.results.api.opening.amalgamation.request.Amg345Views.SubmitResult;
import ca.bc.gov.nrs.results.api.opening.tombstone.Tombstone;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneKeys;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.security.ResultsAccessGuard;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.ResourceBundleMessageSource;

/** RESULTS345 service flows: Go, Select as Primary / Add, Submit Amalgamation. */
class Amg345ServiceTest {

  static final UserContext USER = new UserContext("IDIR\\U", "RESULTS_UPDATE", true, 10L, "D", "", "");

  TombstoneService tombstones;
  Amg345Dao dao;
  Amg345Writer writer;
  Amg345Mail mail;
  AmalgamationDao amalgamations;
  ResultsAccessGuard guard;
  Amg345Service service;

  @BeforeEach
  void setUp() {
    tombstones = mock(TombstoneService.class);
    dao = mock(Amg345Dao.class);
    writer = mock(Amg345Writer.class);
    mail = mock(Amg345Mail.class);
    amalgamations = mock(AmalgamationDao.class);
    guard = mock(ResultsAccessGuard.class);
    ResourceBundleMessageSource ms = new ResourceBundleMessageSource();
    ms.setBasenames("messages/legacy", "messages/results");
    ms.setDefaultEncoding("UTF-8");
    service = new Amg345Service(tombstones, dao, writer, mail, amalgamations, guard, ms);
    when(dao.opening(any())).thenAnswer(i -> {
      Facts f = i.getArgument(0);
      return new Opening(f.openingId(), f.adminDistrictNo(), f.statusCode(), "10", "2020-01-01", null, null, null);
    });
  }

  static Tombstone tombstone(long id, String status) {
    TombstoneKeys keys = new TombstoneKeys("10", "", "", "", "", "", "", Long.toString(id), "", "", "", "", "");
    return new Tombstone(keys, status, status, "", "", "", "", "", "", "", 1L, true, true);
  }

  @Test
  void goOnANonAppOpeningShowsTheLegacyConfirmation() {
    when(tombstones.requireViewable(5L, USER)).thenReturn(tombstone(5, "AMG"));
    when(dao.facts(5L)).thenReturn(new Facts(5, 10L, "AMG"));
    Candidate c = service.get(5, USER);
    assertThat(c.opening().openingId()).isEqualTo(5);
    assertThat(c.messages()).extracting(UiMessage::text)
        .containsExactly("Only Openings with a status of APP can be selected for amalgamation.");
  }

  @Test
  void addChecksTheOpeningAgainstThePrimarysDistrict() {
    when(dao.facts(2L)).thenReturn(new Facts(2, 11L, "APP"));
    when(dao.facts(1L)).thenReturn(new Facts(1, 10L, "APP"));
    assertThatThrownBy(() -> service.select(new SelectionRequest(2L, 1L, List.of()), false, USER))
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations()).extracting(RuleViolation::key)
            .containsExactly("results.web.error.usr.app.district.not.same"));
    verify(tombstones).requireViewable(2L, USER);
  }

  @Test
  void addReturnsTheRow() {
    when(dao.facts(2L)).thenReturn(new Facts(2, 10L, "APP"));
    when(dao.facts(1L)).thenReturn(new Facts(1, 10L, "APP"));
    assertThat(service.select(new SelectionRequest(2L, 1L, List.of()), false, USER).openingId()).isEqualTo(2);
  }

  @Test
  void submitWritesMailsAndReturnsTheLegacyMessagesInOrder() {
    Map<Long, Facts> locked = new LinkedHashMap<>();
    locked.put(1L, new Facts(1, 10L, "APP"));
    locked.put(2L, new Facts(2, 10L, "APP"));
    when(dao.lock(List.of(1L, 2L))).thenReturn(locked);
    when(writer.save(List.of(1L, 2L), "IDIR\\U", "N")).thenReturn(new Amg345Writer.Saved(900, 70));
    when(amalgamations.latestAuditEvent(900)).thenReturn(4444L);
    when(mail.submitted(900, "IDIR\\U", "1,2,", 10L, 4444L)).thenReturn(List.of(UiMessage.info("no email")));

    SubmitResult r = service.submit(new SubmitRequest(1L, List.of(2L)), USER);
    assertThat(r.newOpeningId()).isEqualTo(900);
    assertThat(r.amalgamationId()).isEqualTo(70);
    assertThat(r.messages()).extracting(UiMessage::text).containsExactly("no email", "Save successful.",
        "Amalgamation submission succeeded. Request now under review by the district manager.");
    verify(guard).assertCanUpdateOpening(1L, USER);
    verify(guard).assertCanUpdateOpening(2L, USER);
  }

  @Test
  void submitWithoutAListIsRefused() {
    assertThatThrownBy(() -> service.submit(new SubmitRequest(1L, List.of()), USER))
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations()).extracting(RuleViolation::key)
            .containsExactly(Amg345Rules.INCOMPLETE));
    verify(writer, never()).save(any(), anyString(), anyString());
  }

  @Test
  void submitRefusesAnOpeningNoLongerApp() {
    when(dao.lock(List.of(1L, 2L))).thenReturn(Map.of(1L, new Facts(1, 10L, "APP"), 2L, new Facts(2, 10L, "AMG")));
    assertThatThrownBy(() -> service.submit(new SubmitRequest(1L, List.of(2L)), USER))
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations()).extracting(RuleViolation::key)
            .containsExactly(Amg345Rules.NOT_APP));
    verify(writer, never()).save(any(), anyString(), anyString());
  }

  @Test
  void submitStopsWhenTheUserCannotUpdateAnOpening() {
    doThrow(new BusinessRuleException(RuleViolation.error("results.error.opening.licensee")))
        .when(guard).assertCanUpdateOpening(eq(2L), any());
    assertThatThrownBy(() -> service.submit(new SubmitRequest(1L, List.of(2L)), USER))
        .isInstanceOf(BusinessRuleException.class);
    verify(dao, never()).lock(any());
    verify(amalgamations, never()).latestAuditEvent(anyLong());
  }
}
