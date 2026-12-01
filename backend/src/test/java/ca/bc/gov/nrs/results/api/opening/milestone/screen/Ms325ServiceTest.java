package ca.bc.gov.nrs.results.api.opening.milestone.screen;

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
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.opening.comment.CommentDao;
import ca.bc.gov.nrs.results.api.opening.milestone.MilestoneDeclaration;
import ca.bc.gov.nrs.results.api.opening.milestone.MilestoneRecalc;
import ca.bc.gov.nrs.results.api.opening.tombstone.Tombstone;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneKeys;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport.OpeningWriteContext;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.security.WebadeActions;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.security.access.AccessDeniedException;

/** RESULTS325 service: GET flags, Save and Undeclare checks and their write order. */
class Ms325ServiceTest {

  private static final UserContext USER = new UserContext("IDIR\\ME", "RESULTS_DECLARATION", false, null, "",
      "00099999", "00");
  private static final Ms325Service.Caller DECL = new Ms325Service.Caller(USER, Set.of("RESULTS_DECLARATION"));
  private static final Ms325Service.Caller ADMIN = new Ms325Service.Caller(USER, Set.of("RESULTS_SYSTEM_ADMIN"));
  private static final Ms325Service.Caller UPD = new Ms325Service.Caller(USER, Set.of("RESULTS_UPDATE"));

  private final Ms325Dao dao = mock(Ms325Dao.class);
  private final TombstoneService tombstones = mock(TombstoneService.class);
  private final OpeningWriteSupport writes = mock(OpeningWriteSupport.class);
  private final MilestoneDeclaration declarations = mock(MilestoneDeclaration.class);
  private final MilestoneRecalc recalc = mock(MilestoneRecalc.class);
  private final AuditService audit = mock(AuditService.class);
  private final CommentDao comments = mock(CommentDao.class);
  private final WebadeActions webade = mock(WebadeActions.class);
  private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
  private final Clock clock = Clock.fixed(Instant.parse("2026-11-30T18:00:00Z"), ZoneId.of("UTC"));
  private final Ms325Service service = new Ms325Service(dao, tombstones, writes, declarations, recalc, audit,
      comments, webade, jdbc, clock);
  private final List<String> sql = new ArrayList<>();

  private static Tombstone tombstone(String status, String client) {
    return new Tombstone(new TombstoneKeys("", client, "00", "", "", "", "", "42", "", "A12345", "", "", ""),
        status, "", "", "", "", "", "", "", "FTML", 7L, true, true);
  }

  private static Map<String, Object> gridRow(String type, String declaredUser, String dueEarly) {
    Map<String, Object> r = new HashMap<>();
    r.put("STOCKING_STANDARD_UNIT_ID", new BigDecimal("5"));
    r.put("STANDARDS_UNIT_ID", "A1");
    r.put("NET_AREA", new BigDecimal("12.50"));
    r.put("EARLY_OFFSET_YEARS", type == null ? null : new BigDecimal("12"));
    r.put("LATE_OFFSET_YEARS", type == null ? null : new BigDecimal("20"));
    r.put("DUE_EARLY_DATE", dueEarly);
    r.put("SILV_MILESTONE_TYPE", type);
    r.put("SILV_MILESTONE", type == null ? null : "Free Growing");
    r.put("DECLARED_DATE", declaredUser == null ? null : "2020-01-01");
    r.put("DECLARED_USERID", declaredUser);
    r.put("REVISION_COUNT", type == null ? null : new BigDecimal("3"));
    r.put("EXTENT_FEASIBLE_DECLARED_IND", type == null ? null : "N");
    r.put("COMMENT_IND", "Yes");
    return r;
  }

  @BeforeEach
  void setUp() {
    when(tombstones.requireViewable(eq(42L), any())).thenReturn(tombstone("APP", "00012345"));
    when(webade.can(anyString())).thenReturn(true);
    when(dao.forestCoverExistInd(42L)).thenReturn("Y");
    when(dao.complianceRule(42L)).thenReturn("HARVEST");
    when(dao.rows(42L)).thenReturn(List.of(gridRow("FG", "IDIR\\OTHER", ""), gridRow(null, null, null)));
    when(dao.comments(42L)).thenReturn(List.of(Map.of("STOCKING_STANDARD_UNIT_ID", new BigDecimal("5"),
        "SILV_MILESTONE_TYPE_CODE", "FG", "SILVICULTURE_COMMENT_ID", new BigDecimal("900"), "COMMENT_DATE",
        "2020-01-02", "COMMENT_TEXT", "hello", "UPDATE_USERID", "IDIR\\OTHER", "REVISION_COUNT", new BigDecimal("1"))));
    milestone("IDIR\\OTHER", "2020-01-01");
    when(writes.begin(eq(42L), any(), eq(USER))).thenReturn(new OpeningWriteContext(42L, "APP", 7L, USER));
    when(jdbc.update(anyString(), any(SqlParameterSource.class))).thenAnswer(i -> {
      sql.add(i.getArgument(0));
      return 1;
    });
    when(comments.linked(any(), eq("MILSTONE"), anyLong())).thenReturn(true);
  }

  private void milestone(String declaredUser, String declaredDate) {
    Map<String, Object> m = new HashMap<>();
    m.put("DECLARED_USERID", declaredUser);
    m.put("DECLARED_DATE", declaredDate);
    m.put("EXTENT_FEASIBLE_DECLARED_IND", "N");
    when(dao.milestone(42L, 5L, "FG")).thenReturn(List.of(m));
  }

  private static Ms325Views.DeclareRequest declare(String date, boolean authorized,
      List<Ms325Views.CommentInput> c) {
    return new Ms325Views.DeclareRequest(null, 7L, 5L, "FG", 3L, date, "Y", authorized, c);
  }

  // ── GET ──

  @Test
  void getBuildsRowsCommentsAndFlags() {
    Ms325Views.Screen s = service.get(42L, DECL);
    verify(tombstones).requireViewable(42L, USER);
    assertThat(s.complianceDateInd()).isEqualTo("HARVEST");
    assertThat(s.saveAllowed()).isTrue();
    assertThat(s.declaredDateDisabled()).isFalse();
    Ms325Views.Row fg = s.rows().get(0);
    assertThat(fg.netArea()).isEqualTo("12.5");
    assertThat(fg.dueEarly()).isEqualTo("12");
    assertThat(fg.updateFcExistInd()).isEqualTo("Y");
    assertThat(fg.updateEnabled()).isTrue();
    // Declaration user, someone else declared it and the clients differ.
    assertThat(fg.undeclareEnabled()).isFalse();
    assertThat(fg.comments()).extracting(Ms325Views.Comment::commentText).containsExactly("hello");
    Ms325Views.Row empty = s.rows().get(1);
    assertThat(empty.silvMilestoneType()).isEmpty();
    assertThat(empty.revisionCount()).isNull();
    assertThat(empty.updateEnabled()).isFalse();
    assertThat(empty.comments()).isEmpty();
    assertThat(service.get(42L, ADMIN).rows().get(0).undeclareEnabled()).isTrue();
    assertThat(service.get(42L, UPD).rows().get(0).updateEnabled()).isFalse();
  }

  @Test
  void getButtonsNeedTheirActions() {
    when(webade.can(Ms325Service.UNDECLARE)).thenReturn(false);
    assertThat(service.get(42L, ADMIN).rows().get(0).undeclareEnabled()).isFalse();
    when(webade.can(Ms325Service.SAVE)).thenReturn(false);
    Ms325Views.Screen s = service.get(42L, ADMIN);
    assertThat(s.saveAllowed()).isFalse();
    assertThat(s.rows().get(0).updateEnabled()).isFalse();
  }

  // ── RESULTS326 ──

  @Test
  void authorizationTokenIsOpeningLicenceUser() {
    assertThat(service.authorize(42L, DECL)).isEqualTo(new Ms325Views.Authorization("42", "A12345", "IDIR\\ME"));
    assertThatThrownBy(() -> service.authorize(42L, UPD)).isInstanceOf(AccessDeniedException.class);
  }

  // ── Save ──

  @Test
  void saveInLegacyOrder() {
    milestone("", "");
    service.declare(42L, declare("2026-11-30", true, List.of(new Ms325Views.CommentInput(null, null, "new"),
        new Ms325Views.CommentInput(900L, 1L, "changed"), new Ms325Views.CommentInput(null, null, ""))), DECL);
    ArgumentCaptor<MilestoneDeclaration.Declaration> d = ArgumentCaptor.forClass(MilestoneDeclaration.Declaration.class);
    ArgumentCaptor<AuditEventRequest> ev = ArgumentCaptor.forClass(AuditEventRequest.class);
    InOrder order = inOrder(writes, audit, declarations, recalc, jdbc);
    order.verify(writes).begin(eq(42L), any(), eq(USER));
    order.verify(audit).preserve();
    order.verify(audit).startEvent(ev.capture());
    order.verify(declarations).declare(d.capture(), eq(USER));
    order.verify(recalc).updateCutblockStatus(42L, USER);
    order.verify(audit).recover(null);
    order.verify(jdbc).update(anyString(), any(SqlParameterSource.class));
    order.verify(audit).stop();
    order.verify(declarations).insertComment(5L, "FG", "new", USER);
    order.verify(jdbc).update(anyString(), any(SqlParameterSource.class));
    assertThat(ev.getValue().actionCode()).isEqualTo("MIL");
    assertThat(ev.getValue().description()).isEqualTo("Milestone was modified.");
    assertThat(ev.getValue().openingStatus()).isEqualTo("APP");
    assertThat(d.getValue().declaredDate()).isEqualTo(LocalDate.of(2026, 11, 30));
    assertThat(d.getValue().declaredUserid()).isEqualTo("IDIR\\ME");
    assertThat(d.getValue().extentFeasibleDeclaredInd()).isEqualTo("Y");
    assertThat(d.getValue().revisionCount()).isEqualTo(3L);
    assertThat(sql.get(0)).startsWith("UPDATE the.opening SET").contains("revision_count = :revisionCount");
    assertThat(sql.get(1)).startsWith("UPDATE the.silviculture_comment SET comment_date = SYSDATE");
    assertThat(sql).hasSize(2);
  }

  @Test
  void unchangedDateKeepsTheDeclaredUser() {
    service.declare(42L, declare("2020-01-01", true, null), ADMIN);
    ArgumentCaptor<MilestoneDeclaration.Declaration> d = ArgumentCaptor.forClass(MilestoneDeclaration.Declaration.class);
    verify(declarations).declare(d.capture(), eq(USER));
    assertThat(d.getValue().declaredUserid()).isEqualTo("IDIR\\OTHER");
  }

  @Test
  void saveNeedsADeclarerRoleAndTheAuthorization() {
    assertThatThrownBy(() -> service.declare(42L, declare("2026-01-01", true, null), UPD))
        .isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> service.declare(42L, declare("2026-01-01", false, null), ADMIN))
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations().get(0).key())
            .isEqualTo("results.error.milestone.authorization.required"));
    verify(writes, never()).begin(anyLong(), any(), any());
  }

  @Test
  void saveOwnershipAndValidatorsBeforeTheWrite() {
    assertThatThrownBy(() -> service.declare(42L, declare("2026-01-01", true, null), DECL))
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations().get(0).key())
            .isEqualTo(Ms325Rules.OWNERSHIP));
    assertThatThrownBy(() -> service.declare(42L, declare("2026-12-01", true, null), ADMIN))
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations().get(0).key())
            .isEqualTo("sil.error.usr.field.lessthanequal"));
    assertThatThrownBy(() -> service.declare(42L, new Ms325Views.DeclareRequest(null, 7L, 5L, "FG", 3L, "2026-01-01",
        "Q", true, null), ADMIN))
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations().get(0).key())
            .isEqualTo("results.web.error.invalid.value"));
    verify(writes, never()).begin(anyLong(), any(), any());
  }

  @Test
  void saveStatusLockAndForeignMilestone() {
    for (String s : List.of("AMD", "SUB", "RET", "AMG", "DFT")) {
      when(writes.begin(eq(42L), any(), eq(USER))).thenReturn(new OpeningWriteContext(42L, s, 7L, USER));
      assertThatThrownBy(() -> service.declare(42L, declare("2026-01-01", true, null), ADMIN))
          .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations().get(0).key())
              .isEqualTo("results.error.forbidden"));
    }
    when(dao.milestone(42L, 5L, "FG")).thenReturn(List.of());
    assertThatThrownBy(() -> service.declare(42L, declare("2026-01-01", true, null), ADMIN))
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations().get(0).args())
            .containsExactly("RESULTS_325_MILESTONES", "CHANGE_ITEM", "STOCKING_MILESTONE"));
    verify(declarations, never()).declare(any(), any());
  }

  @Test
  void staleOpeningOrCommentRollsBack() {
    when(jdbc.update(anyString(), any(SqlParameterSource.class))).thenReturn(0);
    assertThatThrownBy(() -> service.declare(42L, declare("2026-01-01", true, null), ADMIN))
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations().get(0).args())
            .containsExactly("RESULTS_325_MILESTONES", "MAINLINE", "OPENING"));
    when(jdbc.update(anyString(), any(SqlParameterSource.class))).thenReturn(1);
    when(comments.linked(any(), eq("MILSTONE"), anyLong())).thenReturn(false);
    assertThatThrownBy(() -> service.declare(42L, declare("2026-01-01", true,
        List.of(new Ms325Views.CommentInput(901L, 1L, "x"))), ADMIN))
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations().get(0).args())
            .containsExactly("RESULTS_132_COMMENT_EDITOR", "CHANGE", "SILVICULTURE_COMMENT"));
  }

  // ── Undeclare ──

  private static Ms325Views.UndeclareRequest undeclare(String note) {
    return new Ms325Views.UndeclareRequest(null, 7L, 5L, "FG", 3L, note);
  }

  @Test
  void undeclareRunsTheCoreUnderTheScreenEvent() {
    service.undeclare(42L, undeclare("reason"), ADMIN);
    InOrder order = inOrder(writes, audit, declarations);
    order.verify(writes).begin(eq(42L), any(), eq(USER));
    order.verify(audit).preserve();
    order.verify(audit).startEvent(any());
    order.verify(declarations).undeclare(42L, 5L, "FG", "reason", 3L, 7L, USER);
    order.verify(audit).recover(null);
    order.verify(audit).stop();
  }

  @Test
  void undeclareChecks() {
    assertThatThrownBy(() -> service.undeclare(42L, undeclare("r"), UPD)).isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> service.undeclare(42L, undeclare(" "), ADMIN))
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations().get(0).key())
            .isEqualTo("results.error.milestone.undeclare.note.required"));
    // A Declaration user may not undeclare another user's declaration of another client's opening.
    assertThatThrownBy(() -> service.undeclare(42L, undeclare("r"), DECL))
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations().get(0).key())
            .isEqualTo(Ms325Rules.OWNERSHIP));
    // Not declared.
    milestone("", "");
    assertThatThrownBy(() -> service.undeclare(42L, undeclare("r"), ADMIN))
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations().get(0).key())
            .isEqualTo("results.error.forbidden"));
    // Status.
    milestone("IDIR\\OTHER", "2020-01-01");
    when(writes.begin(eq(42L), any(), eq(USER))).thenReturn(new OpeningWriteContext(42L, "AMD", 7L, USER));
    assertThatThrownBy(() -> service.undeclare(42L, undeclare("r"), ADMIN))
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations().get(0).key())
            .isEqualTo("results.error.forbidden"));
    verify(declarations, never()).undeclare(anyLong(), anyLong(), any(), any(), anyLong(), any(), any());
  }

  @Test
  void numbersShowAsTheLegacyAdaptor() {
    assertThat(Ms325Service.number(new BigDecimal("12.50"))).isEqualTo("12.5");
    assertThat(Ms325Service.number(new BigDecimal("100"))).isEqualTo("100");
    assertThat(Ms325Service.number(BigDecimal.ZERO)).isEqualTo("0");
    assertThat(Ms325Service.number(null)).isEmpty();
  }
}
