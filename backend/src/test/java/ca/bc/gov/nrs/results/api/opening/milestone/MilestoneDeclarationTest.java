package ca.bc.gov.nrs.results.api.opening.milestone;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.audit.AuditContext;
import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.opening.comment.CommentDao;
import ca.bc.gov.nrs.results.api.opening.comment.CommentOwner;
import ca.bc.gov.nrs.results.api.opening.landstatus.LandStatusService;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

/** RESULTS_MILESTONES DECLARE_EDITS / CHANGE_ITEM / DECLARE_SU_FG / UNDECLARE / INSERT_COMMENT. */
class MilestoneDeclarationTest {

  private static final UserContext USER = new UserContext("IDIR\\DECL", "RESULTS_DECLARATION", true, 1L, "D", "", "");

  private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
  private final AuditService audit = mock(AuditService.class);
  private final LandStatusService landStatus = mock(LandStatusService.class);
  private final CommentDao comments = mock(CommentDao.class);
  private final MilestoneDeclaration core = new MilestoneDeclaration(jdbc, audit, landStatus, comments);
  private final List<String> updates = new ArrayList<>();
  private final List<MapSqlParameterSource> updateParams = new ArrayList<>();

  @BeforeEach
  void setUp() {
    when(jdbc.queryForList(eq(MilestoneDeclaration.SU_FOR_MESSAGE), any(SqlParameterSource.class), eq(String.class)))
        .thenReturn(List.of("A1"));
    forestCover(1L);
    fgDue(LocalDateTime.of(2030, 1, 1, 0, 0));
    when(jdbc.queryForList(eq(MilestoneDeclaration.MILESTONE_FOR_UPDATE), any(SqlParameterSource.class)))
        .thenReturn(List.of(Map.of("REVISION_COUNT", 3)));
    when(jdbc.queryForList(eq(MilestoneDeclaration.MILESTONE_ROW), any(SqlParameterSource.class)))
        .thenReturn(List.of(Map.of("REVISION_COUNT", 4)));
    when(jdbc.queryForList(eq(MilestoneDeclaration.OPENING_STATUS), any(SqlParameterSource.class), eq(String.class)))
        .thenReturn(List.of("APP"));
    when(jdbc.queryForList(eq(MilestoneDeclaration.OPENING_FOR_UPDATE), any(SqlParameterSource.class)))
        .thenReturn(List.of(Map.of("OPENING_STATUS_CODE", "APP")));
    when(jdbc.queryForList(eq(MilestoneDeclaration.OPENING_ROW), any(SqlParameterSource.class)))
        .thenReturn(List.of(Map.of("OPENING_STATUS_CODE", "FG")));
    when(jdbc.queryForList(eq(MilestoneDeclaration.STANDARDS_UNIT_ID), any(SqlParameterSource.class),
        eq(String.class))).thenReturn(List.of("A1"));
    undeclaredFg(0L);
    when(jdbc.update(anyString(), any(SqlParameterSource.class))).thenAnswer(i -> {
      updates.add(i.getArgument(0));
      updateParams.add(i.getArgument(1));
      return 1;
    });
    when(comments.nextCommentId()).thenReturn(900L);
    when(audit.startEvent(any())).thenReturn(new AuditContext(70L, 42L, null, null, "APP", null, "IDIR\\DECL"),
        new AuditContext(71L, 42L, null, null, "APP", null, "IDIR\\DECL"));
  }

  private void forestCover(long n) {
    when(jdbc.queryForObject(eq(MilestoneDeclaration.FOREST_COVER_COUNT), any(SqlParameterSource.class),
        eq(Long.class))).thenReturn(n);
  }

  private void fgDue(LocalDateTime d) {
    when(jdbc.queryForList(eq(MilestoneDeclaration.FG_DUE_EARLY), any(SqlParameterSource.class),
        eq(Timestamp.class))).thenReturn(d == null ? List.of() : List.of(Timestamp.valueOf(d)));
  }

  private void undeclaredFg(long n) {
    when(jdbc.queryForObject(eq(MilestoneDeclaration.FG_UNDECLARED_COUNT), any(SqlParameterSource.class),
        eq(Long.class))).thenReturn(n);
  }

  // ── DECLARE_EDITS ──

  @Test
  void fgBeforeEarlyDueDateFails() {
    List<DeclareEdit> e = core.declareEdits(42L, 5L, "FG", LocalDate.of(2029, 12, 31), false);
    assertThat(e).extracting(DeclareEdit::kind).containsExactly(DeclareEdit.Kind.FG_BEFORE_DUE);
    assertThat(e.get(0).online().key()).isEqualTo("results.web.usr.database.record.FGDeclDue");
    assertThat(e.get(0).esfRef()).isEqualTo(246);
    assertThat(e.get(0).esfValue()).isEqualTo(" Value: SU A1 FG Declared Date=2029-12-31 Due date=2030-01-01");
    assertThat(core.declareEdits(42L, 5L, "FG", LocalDate.of(2030, 1, 1), false)).isEmpty();
  }

  @Test
  void nullDeclaredDateOrMissingFgRowNeverFailsRuleOne() {
    assertThat(core.declareEdits(42L, 5L, "FG", null, false)).isEmpty();
    fgDue(null);
    assertThat(core.declareEdits(42L, 5L, "FG", LocalDate.of(1990, 1, 1), false)).isEmpty();
    // Other types never test the due date.
    fgDue(LocalDateTime.of(2030, 1, 1, 0, 0));
    assertThat(core.declareEdits(42L, 5L, "RG", LocalDate.of(1990, 1, 1), false)).isEmpty();
  }

  @Test
  void fgAndNrNeedForestCoverOnTheOpening() {
    forestCover(0L);
    for (String type : List.of("FG", "NR")) {
      List<DeclareEdit> e = core.declareEdits(42L, 5L, type, LocalDate.of(2031, 1, 1), false);
      assertThat(e).extracting(DeclareEdit::kind).containsExactly(DeclareEdit.Kind.NO_FOREST_COVER);
      assertThat(e.get(0).online().key()).isEqualTo("results.web.usr.database.decl.fg.nr.fc");
      assertThat(e.get(0).online().args()).containsExactly(type);
      assertThat(e.get(0).esfRef()).isEqualTo(273);
      assertThat(e.get(0).esfValue()).isEqualTo(" Value: SU A1 Milestone Type " + type);
    }
    assertThat(core.declareEdits(42L, 5L, "PH", LocalDate.of(2031, 1, 1), false)).isEmpty();
    assertThat(core.declareEdits(42L, 5L, "RG", LocalDate.of(2031, 1, 1), false)).isEmpty();
    // ESF: a submitted polygon / forest cover is enough.
    assertThat(core.declareEdits(42L, 5L, "NR", LocalDate.of(2031, 1, 1), true)).isEmpty();
  }

  @Test
  void bothRulesInLegacyOrder() {
    forestCover(0L);
    assertThat(core.declareEdits(42L, 5L, "FG", LocalDate.of(2000, 1, 1), false)).extracting(DeclareEdit::kind)
        .containsExactly(DeclareEdit.Kind.FG_BEFORE_DUE, DeclareEdit.Kind.NO_FOREST_COVER);
  }

  // ── CHANGE_ITEM ──

  private MilestoneDeclaration.Declaration declaration(String type, String comment) {
    return new MilestoneDeclaration.Declaration(42L, 5L, type, LocalDate.of(2031, 2, 3), "IDIR\\DECL", "Y", 3L,
        comment);
  }

  @Test
  void declareUpdatesTheRowAuditsItAndAddsTheComment() {
    core.declare(declaration("RG", "note"), USER);
    assertThat(updates).containsExactly(MilestoneDeclaration.DECLARE);
    MapSqlParameterSource p = updateParams.get(0);
    assertThat(p.getValue("declared")).isEqualTo(java.sql.Date.valueOf("2031-02-03"));
    assertThat(p.getValue("declaredUserid")).isEqualTo("IDIR\\DECL");
    assertThat(p.getValue("declareInd")).isEqualTo("Y");
    assertThat(p.getValue("hasDate")).isEqualTo("Y");
    assertThat(p.getValue("ext")).isEqualTo("Y");
    assertThat(p.getValue("rc")).isEqualTo(3L);
    verify(audit).record("STOCKING_MILESTONE", "U", Map.of("REVISION_COUNT", 3), Map.of("REVISION_COUNT", 4));
    verify(comments).insertComment(900L, "SU", "MILSTONE", "note", USER);
    verify(comments).insertLink(new CommentOwner("SU", null, 5L, null, "RG", null), "MILSTONE", 900L);
    verify(landStatus, never()).updateCurrentLandStatus(42L);
  }

  @Test
  void clearedDateStoresNoUserAndDeclareIndN() {
    core.declare(new MilestoneDeclaration.Declaration(42L, 5L, "PH", null, "IDIR\\DECL", "N", 3L, null), USER);
    MapSqlParameterSource p = updateParams.get(0);
    assertThat(p.getValue("declared")).isNull();
    assertThat(p.getValue("declaredUserid")).isNull();
    assertThat(p.getValue("declareInd")).isEqualTo("N");
    assertThat(p.getValue("hasDate")).isEqualTo("N");
    verify(comments, never()).nextCommentId();
  }

  @Test
  void declareEditFailureWritesNothing() {
    forestCover(0L);
    assertThatThrownBy(() -> core.declare(declaration("NR", null), USER)).isInstanceOf(BusinessRuleException.class)
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations().get(0).key())
            .isEqualTo("results.web.usr.database.decl.fg.nr.fc"));
    assertThat(updates).isEmpty();
  }

  @Test
  void staleMilestoneRollsBackWithTheKeyedMessage() {
    when(jdbc.update(eq(MilestoneDeclaration.DECLARE), any(SqlParameterSource.class))).thenReturn(0);
    assertThatThrownBy(() -> core.declare(declaration("RG", "x"), USER))
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations().get(0).args())
            .containsExactly("RESULTS_325_MILESTONES", "CHANGE_ITEM", "STOCKING_MILESTONE"));
    verify(comments, never()).nextCommentId();
  }

  @Test
  void fgDeclarationRunsDeclareSuFg() {
    core.declare(declaration("FG", null), USER);
    verify(landStatus).updateCurrentLandStatus(42L);
    assertThat(updates).containsExactly(MilestoneDeclaration.DECLARE, MilestoneDeclaration.OPENING_TO_FG);
  }

  // ── DECLARE_SU_FG ──

  @Test
  void lastFgDeclaredMovesAppToFgWithoutRevisionBump() {
    assertThat(core.declareSuFg(42L, null, USER)).isTrue();
    assertThat(updates).containsExactly(MilestoneDeclaration.OPENING_TO_FG);
    assertThat(MilestoneDeclaration.OPENING_TO_FG).doesNotContain("revision_count");
    verify(audit).record("OPENING", "U", Map.of("OPENING_STATUS_CODE", "APP"), Map.of("OPENING_STATUS_CODE", "FG"));
    InOrder order = inOrder(landStatus, jdbc);
    order.verify(landStatus).updateCurrentLandStatus(42L);
    order.verify(jdbc).update(eq(MilestoneDeclaration.OPENING_TO_FG), any(SqlParameterSource.class));
  }

  @Test
  void openFgOrOtherStatusKeepsTheStatus() {
    undeclaredFg(1L);
    assertThat(core.declareSuFg(42L, "APP", USER)).isFalse();
    undeclaredFg(0L);
    for (String s : List.of("AMD", "SUB", "FG")) assertThat(core.declareSuFg(42L, s, USER)).isFalse();
    assertThat(updates).isEmpty();
    verify(landStatus, org.mockito.Mockito.times(4)).updateCurrentLandStatus(42L);
  }

  // ── UNDECLARE ──

  @Test
  void undeclareInLegacyOrderWithBothEvents() {
    AuditContext outer = new AuditContext(60L, 42L, null, null, "APP", null, "IDIR\\DECL");
    when(audit.preserve()).thenReturn(outer);
    when(jdbc.queryForList(eq(MilestoneDeclaration.OPENING_STATUS), any(SqlParameterSource.class), eq(String.class)))
        .thenReturn(List.of("APP"));
    assertThat(core.undeclare(42L, 5L, "RG", "wrong date", 3L, 9L, USER)).isFalse();

    ArgumentCaptor<AuditEventRequest> ev = ArgumentCaptor.forClass(AuditEventRequest.class);
    InOrder order = inOrder(audit, comments, jdbc);
    order.verify(audit).preserve();
    order.verify(audit, org.mockito.Mockito.times(2)).startEvent(ev.capture());
    order.verify(comments).insertComment(900L, "SU", "MILSTONE", "UNDECLARE: wrong date", USER);
    order.verify(jdbc).update(eq(MilestoneDeclaration.UNDECLARE), any(SqlParameterSource.class));
    order.verify(audit).record(eq("STOCKING_MILESTONE"), eq("U"), any(), any());
    order.verify(audit).deleteEmptyEvent(71L);
    order.verify(audit).recover(outer);
    assertThat(ev.getAllValues().get(0).description()).isEqualTo("Milestone was modified.");
    assertThat(ev.getAllValues().get(0).actionCode()).isEqualTo("MIL");
    assertThat(ev.getAllValues().get(0).openingStatus()).isNull();
    assertThat(ev.getAllValues().get(0).forceEventCreate()).isFalse();
    assertThat(ev.getAllValues().get(1).description())
        .isEqualTo("Milestone was undeclared.  SU:A1  SSID:5  SMTC:RG wrong date");
    assertThat(ev.getAllValues().get(1).forceEventCreate()).isTrue();
    assertThat(MilestoneDeclaration.UNDECLARE).doesNotContain("declaration_submitted_date");
    assertThat(updates).containsExactly(MilestoneDeclaration.UNDECLARE);
  }

  @Test
  void undeclaringAnFgOpeningGoesBackToAppWithRevisionCheck() {
    when(jdbc.queryForList(eq(MilestoneDeclaration.OPENING_STATUS), any(SqlParameterSource.class), eq(String.class)))
        .thenReturn(List.of("FG"));
    undeclaredFg(1L);
    assertThat(core.undeclare(42L, 5L, "FG", "n", 3L, 9L, USER)).isTrue();
    assertThat(updates.get(1)).isEqualTo(MilestoneDeclaration.OPENING_TO_APP + " AND revision_count = :rc");
    assertThat(updateParams.get(1).getValue("rc")).isEqualTo(9L);
    verify(audit).record(eq("OPENING"), eq("U"), any(), any());
  }

  @Test
  void staleUndeclareThrowsInsteadOfContinuing() {
    when(jdbc.update(eq(MilestoneDeclaration.UNDECLARE), any(SqlParameterSource.class))).thenReturn(0);
    assertThatThrownBy(() -> core.undeclare(42L, 5L, "RG", "n", 3L, 9L, USER))
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations().get(0).args())
            .containsExactly("RESULTS_MILESTONES", "UNDECLARE", "STOCKING_MILESTONE"));
    verify(audit, never()).deleteEmptyEvent(any(Long.class));
  }

  @Test
  void missingMilestoneIsRecordModified() {
    when(jdbc.queryForList(eq(MilestoneDeclaration.MILESTONE_ROW), any(SqlParameterSource.class)))
        .thenReturn(List.of());
    assertThatThrownBy(() -> core.undeclare(42L, 5L, "RG", "n", 3L, 9L, USER))
        .isInstanceOf(BusinessRuleException.class);
    assertThat(updates).isEmpty();
  }
}
