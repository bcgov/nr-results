package ca.bc.gov.nrs.results.api.opening.amalgamation.request;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.amalgamation.request.Amg345Writer.Saved;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

/** RESULTS_OPENING_AMALGAMATION.SAVE port: writes, audit events and the "already amalgamated" rule. */
class Amg345WriterTest {

  NamedParameterJdbcTemplate jdbc;
  JdbcTemplate plain;
  AuditService audit;
  OpeningWriteSupport writes;
  Amg345Writer writer;

  @BeforeEach
  void setUp() {
    jdbc = mock(NamedParameterJdbcTemplate.class);
    plain = mock(JdbcTemplate.class);
    audit = mock(AuditService.class);
    writes = mock(OpeningWriteSupport.class);
    when(jdbc.getJdbcTemplate()).thenReturn(plain);
    when(plain.queryForObject(Amg345Writer.NEXT_OPENING_ID, Long.class)).thenReturn(900L);
    when(plain.queryForObject(Amg345Writer.NEXT_CBOA_ID, Long.class)).thenReturn(800L);
    when(plain.queryForObject(Amg345Writer.NEXT_AMALGAMATION_ID, Long.class)).thenReturn(70L);
    when(jdbc.queryForObject(eq(Amg345Writer.IN_AMALGAMATION), any(SqlParameterSource.class), eq(Number.class)))
        .thenReturn(0);
    when(jdbc.update(anyString(), any(SqlParameterSource.class))).thenReturn(1);
    when(writes.lockRow(anyString(), anyString(), any())).thenReturn(Map.of("OPENING_STATUS_CODE", "APP"));
    writer = new Amg345Writer(jdbc, audit, writes);
  }

  @Test
  void createsTheAmgOpeningAndTheRequestWithLegacyAuditEvents() {
    Saved saved = writer.save(List.of(1L, 2L), "IDIR\\U", "N");
    assertThat(saved).isEqualTo(new Saved(900, 70));

    ArgumentCaptor<AuditEventRequest> events = ArgumentCaptor.forClass(AuditEventRequest.class);
    verify(audit, org.mockito.Mockito.times(4)).startEvent(events.capture());
    assertThat(events.getAllValues()).extracting(AuditEventRequest::openingId, AuditEventRequest::actionCode,
        AuditEventRequest::description, AuditEventRequest::openingStatus).containsExactly(
            org.assertj.core.groups.Tuple.tuple(900L, "UPD", "Opening/Tenure Online Amalgamation Entry", "APP"),
            org.assertj.core.groups.Tuple.tuple(900L, "SUB", "Opening Amalgamation Submission", "AMG"),
            org.assertj.core.groups.Tuple.tuple(1L, "UPD", "Opening ID 1 Submitted for Amalgamation.", "AMG"),
            org.assertj.core.groups.Tuple.tuple(2L, "UPD", "Opening ID 2 Submitted for Amalgamation.", "AMG"));

    InOrder order = inOrder(jdbc);
    order.verify(jdbc).update(eq(Amg345Writer.INSERT_OPENING), argThat((SqlParameterSource p) ->
        Long.valueOf(900).equals(p.getValue("newId")) && Long.valueOf(1).equals(p.getValue("primary"))
            && Integer.valueOf(7).equals(p.getValue("defaultPct"))));
    order.verify(jdbc).update(eq(Amg345Writer.INSERT_CBOA), any(SqlParameterSource.class));
    order.verify(jdbc).update(eq(Amg345Writer.INSERT_AMALGAMATION), argThat((SqlParameterSource p) ->
        "N".equals(p.getValue("xml")) && Long.valueOf(900).equals(p.getValue("openingId"))));
    order.verify(jdbc).update(eq(Amg345Writer.INSERT_AMALGAMATED), argThat((SqlParameterSource p) ->
        Long.valueOf(1).equals(p.getValue("id")) && "Y".equals(p.getValue("primary"))));
    order.verify(jdbc).update(eq(Amg345Writer.INSERT_AMALGAMATED), argThat((SqlParameterSource p) ->
        Long.valueOf(2).equals(p.getValue("id")) && "N".equals(p.getValue("primary"))));
    verify(audit).record(eq("OPENING"), eq("I"), any(), any());
    verify(audit).record(eq("CUT_BLOCK_OPEN_ADMIN"), eq("I"), any(), any());
    verify(audit, org.mockito.Mockito.times(2)).record(eq("OPENING"), eq("U"), any(), any());
  }

  @Test
  void anOpeningAlreadyInAnAmalgamationStopsTheRequest() {
    when(jdbc.queryForObject(eq(Amg345Writer.IN_AMALGAMATION),
        argThat((SqlParameterSource p) -> p != null && Long.valueOf(2).equals(p.getValue("id"))), eq(Number.class)))
        .thenReturn(1);
    assertThatThrownBy(() -> writer.save(List.of(1L, 2L), "IDIR\\U", "N"))
        .isInstanceOf(BusinessRuleException.class)
        .satisfies(e -> {
          RuleViolation v = ((BusinessRuleException) e).getViolations().get(0);
          assertThat(v.key()).isEqualTo("results.web.usr.database.record.openingAlreadyInAmalgTable");
          assertThat(v.args()).containsExactly("2");
        });
    verify(jdbc, never()).update(eq(Amg345Writer.INSERT_AMALGAMATED),
        argThat((SqlParameterSource p) -> p != null && Long.valueOf(2).equals(p.getValue("id"))));
  }

  @Test
  void aChildThatVanishedIsRecordModified() {
    when(jdbc.update(eq(Amg345Writer.SUBMIT_OPENING), any(MapSqlParameterSource.class))).thenReturn(0);
    assertThatThrownBy(() -> writer.save(List.of(1L, 2L), "IDIR\\U", "N"))
        .isInstanceOf(BusinessRuleException.class)
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations().get(0).key())
            .isEqualTo("results.web.usr.database.record.modified2"));
  }

  @Test
  void aListOfOneIsRefused() {
    assertThatThrownBy(() -> writer.save(List.of(1L), "IDIR\\U", "N")).isInstanceOf(IllegalArgumentException.class);
  }
}
