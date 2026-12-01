package ca.bc.gov.nrs.results.api.projects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.dao.ClientDao;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.opening.activity.AtuAudit;
import ca.bc.gov.nrs.results.api.opening.activity.AtuColumn;
import ca.bc.gov.nrs.results.api.opening.activity.AtuDraft;
import ca.bc.gov.nrs.results.api.opening.activity.AtuReader;
import ca.bc.gov.nrs.results.api.opening.activity.AtuRecord;
import ca.bc.gov.nrs.results.api.opening.activity.AtuStore;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

/** RESULTS525 service paths: save (add / change), delete, unit save / remove, Add Activity (R25), Go. */
class Proj525ServiceTest {

  private static final UserContext DIST = new UserContext("IDIR\\D", "RESULTS_UPDATE", true, 10L, "D", "", "");
  private static final Proj525Service.Caller C = new Proj525Service.Caller(DIST, false, false);
  private static final SilvProjectFigures.Aggregates EMPTY = new SilvProjectFigures.Aggregates(null, null, 0, null,
      null, null, null, null, null, null, null, null, null, null, null);

  private Proj525Dao dao;
  private AtuReader atus;
  private AtuStore store;
  private AtuAudit atuAudit;
  private AuditService audit;
  private NamedParameterJdbcTemplate jdbc;
  private Proj525Service s;

  @BeforeEach
  void setUp() {
    dao = mock(Proj525Dao.class);
    atus = mock(AtuReader.class);
    store = mock(AtuStore.class);
    atuAudit = mock(AtuAudit.class);
    audit = mock(AuditService.class);
    jdbc = mock(NamedParameterJdbcTemplate.class);
    s = new Proj525Service(dao, mock(ClientDao.class), atus, store, atuAudit, audit, jdbc, new StaticMessageSource());
    when(dao.figures(anyLong(), any())).thenReturn(EMPTY);
    when(dao.units(anyLong())).thenReturn(List.of());
    when(dao.activityCounts(any())).thenReturn(new SilvProjectRules.ActivityCounts(0, 0));
    when(jdbc.update(anyString(), any(SqlParameterSource.class))).thenReturn(1);
    when(dao.duplicate(any(), any(), any(), any())).thenReturn(null);
    when(dao.keyOf(any())).thenReturn(null);
  }

  private static Map<String, Object> stored(long id, long org, String status) {
    Map<String, Object> m = new HashMap<>();
    m.put("SILVICULTURE_PROJECT_ID", BigDecimal.valueOf(id));
    m.put("SILV_BASE_CODE", "PL");
    m.put("FISCAL_YEAR", BigDecimal.valueOf(2020));
    m.put("ORG_UNIT_NO", BigDecimal.valueOf(org));
    m.put("SILV_PROJECT_STATUS_CODE", status);
    m.put("UNIT_BID_CODE", "HA");
    m.put("REVISION_COUNT", BigDecimal.valueOf(3));
    m.put("PROJECT_ID", "PL2020DCR0001");
    return m;
  }

  private static Proj525Requests.Save req(String org, Long rc) {
    return new Proj525Requests.Save(org, "PL", "a1", "", "Loc", "", "PLN", "", "2020-05-01", "", "HA", "", "", rc);
  }

  private static String key(Throwable e) {
    return ((BusinessRuleException) e).getViolations().get(0).key();
  }

  @Test
  void addInsertsWithDefaultsAfterTheEntryEvent() {
    when(dao.nextId()).thenReturn(42L);
    when(dao.project(42L)).thenReturn(stored(42, 10, "PLN"));
    Proj525Views.Screen screen = s.save(null, req("10", null), C);
    ArgumentCaptor<SilvProjectRules.Values> v = ArgumentCaptor.forClass(SilvProjectRules.Values.class);
    InOrder o = inOrder(audit, dao);
    ArgumentCaptor<AuditEventRequest> ev = ArgumentCaptor.forClass(AuditEventRequest.class);
    o.verify(audit).startEvent(ev.capture());
    o.verify(dao).insert(eq(42L), v.capture(), eq(DIST));
    o.verify(audit).record(eq("SILVICULTURE_PROJECT"), eq("I"), eq(null), any());
    assertThat(ev.getValue().description()).isEqualTo("Project record entry");
    assertThat(v.getValue().projectSequence()).isEqualTo("A1");
    assertThat(v.getValue().fiscalYear()).isEqualTo(BigDecimal.valueOf(2021));
    assertThat(screen.project().silvicultureProjectId()).isEqualTo(42L);
    assertThat(screen.messages()).hasSize(1);
  }

  @Test
  void addInAnotherDistrictIsForbidden() {
    assertThatThrownBy(() -> s.save(null, req("11", null), C))
        .satisfies(e -> assertThat(key(e)).isEqualTo("results.error.forbidden"));
    verify(dao, never()).insert(anyLong(), any(), any());
  }

  @Test
  void duplicateKeyIsRefused() {
    when(dao.duplicate(eq("PL"), eq(BigDecimal.valueOf(2021)), eq(10L), eq("A1"))).thenReturn(7L);
    assertThatThrownBy(() -> s.save(null, req("10", null), C))
        .satisfies(e -> assertThat(key(e)).isEqualTo("results.web.usr.database.record.ProjDup"));
  }

  @Test
  void changeKeepsTheStoredOrgAndTypeAndLocksOnTheRevision() {
    when(dao.lockRow(5L)).thenReturn(stored(5, 10, "PLN"));
    when(dao.project(5L)).thenReturn(stored(5, 10, "PLN"));
    // The posted org unit (11) is ignored: the field was disabled for a saved project.
    s.save(5L, req("11", 3L), C);
    ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
    ArgumentCaptor<MapSqlParameterSource> p = ArgumentCaptor.forClass(MapSqlParameterSource.class);
    verify(jdbc).update(sql.capture(), p.capture());
    assertThat(sql.getValue()).startsWith("UPDATE the.silviculture_project SET")
        .endsWith("AND revision_count = :revisionCount");
    assertThat(p.getValue().getValue("revisionCount")).isEqualTo(3L);
    assertThat(p.getValue().getValues()).containsValue(10L);
    verify(audit).record(eq("SILVICULTURE_PROJECT"), eq("U"), any(), any());
  }

  @Test
  void staleChangeIsRecordModified() {
    when(dao.lockRow(5L)).thenReturn(stored(5, 10, "PLN"));
    when(jdbc.update(anyString(), any(SqlParameterSource.class))).thenReturn(0);
    assertThatThrownBy(() -> s.save(5L, req("10", 2L), C))
        .satisfies(e -> assertThat(key(e)).isEqualTo("results.web.usr.database.record.modified2"));
  }

  @Test
  void deleteValidatesThenRemovesCommentsEventAndRow() {
    when(dao.lockRow(5L)).thenReturn(stored(5, 10, "PLN"));
    Proj525Views.Screen screen = s.delete(5L, new Proj525Requests.Delete(3L), C);
    InOrder o = inOrder(dao, audit, jdbc);
    o.verify(dao).removeComments(5L);
    o.verify(audit).startEvent(any());
    o.verify(jdbc).update(eq("DELETE FROM the.silviculture_project WHERE silviculture_project_id = :w0"
        + " AND revision_count = :revisionCount"), any(SqlParameterSource.class));
    assertThat(screen.project()).isNull();
  }

  @Test
  void deleteOfAnActiveProjectWithActivitiesIsRefused() {
    when(dao.lockRow(5L)).thenReturn(stored(5, 10, "ACT"));
    when(dao.activityCounts(5L)).thenReturn(new SilvProjectRules.ActivityCounts(1, 0));
    assertThatThrownBy(() -> s.delete(5L, new Proj525Requests.Delete(3L), C))
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations()).hasSize(2));
    verify(dao, never()).removeComments(anyLong());
  }

  private static AtuRecord atu(Long project) {
    AtuRecord r = mock(AtuRecord.class);
    when(r.silvicultureProjectId()).thenReturn(project);
    when(r.openingId()).thenReturn(99L);
    when(r.revisionCount()).thenReturn(4L);
    return r;
  }

  @Test
  void saveUnitChangesOnlyTheBidPriceUnderAnOpeningEvent() {
    when(dao.lockRow(5L)).thenReturn(stored(5, 10, "PLN"));
    when(dao.project(5L)).thenReturn(stored(5, 10, "PLN"));
    AtuRecord r = atu(5L);
    when(atus.find(7L)).thenReturn(Optional.of(r));
    try (var drafts = org.mockito.Mockito.mockStatic(AtuDraft.class)) {
      AtuDraft d = mock(AtuDraft.class);
      when(d.set(any(), any())).thenReturn(d);
      when(d.revisionCount(any())).thenReturn(d);
      drafts.when(() -> AtuDraft.of(r)).thenReturn(d);
      s.saveUnit(5L, 7L, new Proj525Requests.SaveUnit("12.50", 4L), C);
      verify(d).set(AtuColumn.UNIT_BID_PRICE, new BigDecimal("12.50"));
      verify(atuAudit).setupAudit(99L, null, "IDIR\\D");
      verify(store).change(d, DIST);
    }
  }

  @Test
  void unitOfAnotherProjectOrGoneIsRecordModified() {
    when(dao.lockRow(5L)).thenReturn(stored(5, 10, "PLN"));
    AtuRecord other = atu(6L);
    when(atus.find(7L)).thenReturn(Optional.of(other));
    assertThatThrownBy(() -> s.removeUnit(5L, 7L, new Proj525Requests.RemoveUnit(4L), C))
        .satisfies(e -> assertThat(key(e)).isEqualTo("results.web.usr.database.record.modified2"));
    when(atus.find(8L)).thenReturn(Optional.empty());
    assertThatThrownBy(() -> s.saveUnit(5L, 8L, new Proj525Requests.SaveUnit("", 4L), C))
        .satisfies(e -> assertThat(key(e)).isEqualTo("results.web.usr.database.record.modified2"));
    verify(store, never()).change(any(), any());
  }

  @Test
  void treProjectsTakeNoUnitBidPrice() {
    Map<String, Object> tre = stored(5, 10, "PLN");
    tre.put("UNIT_BID_CODE", "TRE");
    when(dao.lockRow(5L)).thenReturn(tre);
    assertThatThrownBy(() -> s.saveUnit(5L, 7L, new Proj525Requests.SaveUnit("1", 4L), C))
        .satisfies(e -> assertThat(key(e)).isEqualTo("results.web.error.project.unitBidPriceInvalid"));
  }

  @Test
  void assignTouchesTheProjectAtTheLoadedRevisionR25() {
    when(dao.lockRow(5L)).thenReturn(stored(5, 10, "PLN"));
    when(dao.project(5L)).thenReturn(stored(5, 10, "PLN"));
    s.assign(5L, new Proj525Requests.Assign(List.of(7L, 8L), 3L), C);
    InOrder o = inOrder(dao, jdbc);
    o.verify(dao).assignActivities(5L, List.of(7L, 8L), DIST);
    o.verify(jdbc).update(eq("UPDATE the.silviculture_project SET update_userid = :updateUserid,"
        + " update_timestamp = SYSDATE, revision_count = revision_count + 1 WHERE silviculture_project_id = :w0"
        + " AND revision_count = :revisionCount"), any(SqlParameterSource.class));
  }

  @Test
  void assignToAStaleProjectRollsBackR25() {
    when(dao.lockRow(5L)).thenReturn(stored(5, 10, "PLN"));
    when(jdbc.update(anyString(), any(SqlParameterSource.class))).thenReturn(0);
    assertThatThrownBy(() -> s.assign(5L, new Proj525Requests.Assign(List.of(7L), 2L), C))
        .satisfies(e -> assertThat(key(e)).isEqualTo("results.web.usr.database.record.modified2"));
    assertThatThrownBy(() -> s.assign(5L, new Proj525Requests.Assign(List.of(7L), null), C))
        .satisfies(e -> assertThat(key(e)).isEqualTo("results.web.usr.database.record.modified2"));
  }

  @Test
  void assignToACancelledProjectIsForbidden() {
    when(dao.lockRow(5L)).thenReturn(stored(5, 10, "CAN"));
    assertThatThrownBy(() -> s.assign(5L, new Proj525Requests.Assign(List.of(7L), 3L), C))
        .satisfies(e -> assertThat(key(e)).isEqualTo("results.error.forbidden"));
    verify(dao, never()).assignActivities(anyLong(), any(), any());
  }

  @Test
  void goUpperCasesBaseAndOrgButNotTheSequence() {
    when(dao.keyOf(new SilvProjectKey("PL", "2020", "DCR", "a1"))).thenReturn(null);
    assertThatThrownBy(() -> s.lookup("pl2020dcra1", C))
        .satisfies(e -> assertThat(key(e)).isEqualTo("results.web.usr.database.no.records.found"));
    verify(dao).keyOf(new SilvProjectKey("PL", "2020", "DCR", "a1"));
  }

  @Test
  void blankFormJudgesPermissionOnTheDefaultOrg() {
    assertThat(s.blank(C).userPermission()).isTrue();
    // A district user's default org unit is their own, so the blank form is always theirs; Add New is
    // disabled for project viewers.
    assertThat(s.blank(new Proj525Service.Caller(DIST, false, true)).projectView()).isTrue();
  }
}
