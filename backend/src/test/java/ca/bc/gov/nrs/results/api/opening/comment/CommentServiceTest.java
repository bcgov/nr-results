package ca.bc.gov.nrs.results.api.opening.comment;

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

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.security.ResultsAccessGuard;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

class CommentServiceTest {

  private static final UserContext USER = new UserContext("IDIR\\JSMITH", "RESULTS_UPDATE", true, 1817L, "D", "", "");

  private final CommentDao dao = mock(CommentDao.class);
  private final TombstoneService tombstone = mock(TombstoneService.class);
  private final ResultsAccessGuard guard = mock(ResultsAccessGuard.class);
  private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
  private final CommentService service = new CommentService(dao, tombstone, guard, jdbc);

  private static CommentHeader header(String openingId, String status) {
    return new CommentHeader("DCK - Chilliwack", "00012345", "00", "ACME", openingId, "82A 007 1.2 12", "A12345",
        "1", "B1", "FTML", status, "Here", "", "");
  }

  private static List<String> keys(Throwable e) {
    return ((BusinessRuleException) e).getViolations().stream().map(RuleViolation::key).toList();
  }

  @BeforeEach
  void setUp() {
    when(dao.openingHeader(42L)).thenReturn(List.of(header("42", "Approved")));
    when(dao.lockedStatusDescriptions()).thenReturn(List.of("Retired", "Amalgamate"));
    when(dao.commentTypeSourceXref(anyString(), anyString())).thenReturn(null);
    when(dao.commentTypeSourceXref("OPEN", "GENERAL")).thenReturn("OPEN");
    when(dao.commentTypeSourceXref("OPEN", "STOCKING")).thenReturn("OPEN");
    when(dao.commentTypeSourceXref("SU", "GENERAL")).thenReturn("SU");
    when(dao.typeDescription("GENERAL")).thenReturn(List.of("General"));
    when(dao.nextCommentId()).thenReturn(900L);
  }

  private CommentViews.SaveRequest open(String type, Long rc, String text) {
    return new CommentViews.SaveRequest("OPEN", type, null, null, null, rc, text);
  }

  @Test
  void summaryChecksViewSecurityAndReturnsTheTypes() {
    when(dao.summaryTypes(42L)).thenReturn(List.of(new CommentViews.TypeIndicator("GENERAL", "General", "Yes")));
    CommentViews.Summary s = service.summary(42L, USER);
    verify(tombstone).requireViewable(42L, USER);
    assertThat(s.types()).extracting(CommentViews.TypeIndicator::commentInd).containsExactly("Yes");
  }

  @Test
  void summaryWithoutAPrimeLicenceIsTheLegacyRecordInvalid() {
    when(dao.openingHeader(43L)).thenReturn(List.of());
    assertThatThrownBy(() -> service.summary(43L, USER)).satisfies(e -> {
      RuleViolation v = ((BusinessRuleException) e).getViolations().get(0);
      assertThat(v.key()).isEqualTo("results.web.usr.database.record.invalid");
      assertThat(v.args()).containsExactly("RESULTS_130_COMMENT_SUMMARY", "GET", CommentService.OPENING_TABLES);
    });
  }

  @Test
  void goRefusesAnUnknownSourceTypeCombination() {
    assertThatThrownBy(() -> service.list(42L, CommentOwner.opening(42L), "BOGUS", USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.error.invalid.value"));
    verify(dao, never()).list(any(), any());
  }

  @Test
  void listShowsTheStatusLock() {
    when(dao.openingHeader(42L)).thenReturn(List.of(header("42", "Retired")));
    when(dao.list(any(), eq("GENERAL"))).thenReturn(List.of(new CommentViews.Row(1L, "GENERAL", "2024-01-02", "x")));
    CommentViews.ListView l = service.list(42L, CommentOwner.opening(42L), "GENERAL", USER);
    assertThat(l.statusLocked()).isTrue();
    assertThat(l.rows()).hasSize(1);
  }

  @Test
  void aStandardsUnitOfAnotherOpeningIsNotFound() {
    when(dao.stockingUnitHeader(7L)).thenReturn(List.of(header("99", "Approved")));
    CommentOwner su = new CommentOwner("SU", 42L, 7L, null, null, null);
    assertThatThrownBy(() -> service.list(42L, su, "GENERAL", USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.usr.database.record.invalid"));
  }

  @Test
  void addNewReportsTheMissingType() {
    assertThatThrownBy(() -> service.newComment(42L, CommentOwner.opening(42L), "", USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("sil.error.usr.required"));
  }

  @Test
  void addNewReturnsABlankEditor() {
    CommentViews.Detail d = service.newComment(42L, CommentOwner.opening(42L), "GENERAL", USER);
    assertThat(d.commentId()).isNull();
    assertThat(d.typeDescription()).isEqualTo("General");
    assertThat(d.revisionCount()).isNull();
  }

  @Test
  void detailsOfACommentOfAnotherOwnerIsNotFound() {
    when(dao.linked(any(), eq("GENERAL"), eq(5L))).thenReturn(false);
    assertThatThrownBy(() -> service.get(42L, CommentOwner.opening(42L), "GENERAL", 5L, USER)).satisfies(e -> {
      RuleViolation v = ((BusinessRuleException) e).getViolations().get(0);
      assertThat(v.args()).containsExactly("RESULTS_132_COMMENT_EDITOR", "GET", "SILVICULTURE_COMMENT");
    });
  }

  @Test
  void saveValidatesTheTextBeforeAnythingElse() {
    assertThatThrownBy(() -> service.save(42L, null, open("GENERAL", null, ""), USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.error.usr.cannot.be.blank"));
    verify(tombstone, never()).requireViewable(anyLong(), any());
  }

  @Test
  void addInsertsTheCommentThenItsLinkAfterTheFence() {
    when(dao.linked(any(), eq("GENERAL"), eq(900L))).thenReturn(true);
    when(dao.comment(900L)).thenReturn(List.of(Map.of("COMMENT_DATE", "2024-05-01", "UPDATE_USERID", "IDIR\\JSMITH",
        "COMMENT_TEXT", "hello", "REVISION_COUNT", 1)));
    CommentViews.Detail d = service.save(42L, null, open("GENERAL", null, "hello"), USER);
    InOrder o = inOrder(tombstone, guard, dao);
    o.verify(tombstone).requireViewable(42L, USER);
    o.verify(guard).assertCanUpdateOpening(42L, USER);
    o.verify(dao).nextCommentId();
    o.verify(dao).insertComment(900L, "OPEN", "GENERAL", "hello", USER);
    o.verify(dao).insertLink(any(), eq("GENERAL"), eq(900L));
    assertThat(d.commentId()).isEqualTo(900L);
    assertThat(d.revisionCount()).isEqualTo(1L);
  }

  @Test
  void stockingCommentsCannotBeSaved() {
    assertThatThrownBy(() -> service.save(42L, null, open("STOCKING", null, "x"), USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.error.forbidden"));
    verify(dao, never()).insertComment(anyLong(), any(), any(), any(), any());
  }

  @Test
  void aRetiredOpeningCannotGetComments() {
    when(dao.openingHeader(42L)).thenReturn(List.of(header("42", "Retired")));
    assertThatThrownBy(() -> service.save(42L, null, open("GENERAL", null, "x"), USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.error.forbidden"));
  }

  @Test
  void anUnknownCombinationIsRefusedInsteadOfTheForeignKeyError() {
    assertThatThrownBy(() -> service.save(42L, null, open("BOGUS", null, "x"), USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.error.invalid.value"));
  }

  @Test
  void aStaleChangeIsTheKeyedRecordModified() {
    when(dao.linked(any(), eq("GENERAL"), eq(5L))).thenReturn(true);
    when(jdbc.update(anyString(), any(SqlParameterSource.class))).thenReturn(0);
    assertThatThrownBy(() -> service.save(42L, 5L, open("GENERAL", 3L, "x"), USER)).satisfies(e -> {
      RuleViolation v = ((BusinessRuleException) e).getViolations().get(0);
      assertThat(v.key()).isEqualTo("results.web.usr.database.record.modified");
      assertThat(v.args()).containsExactly("RESULTS_132_COMMENT_EDITOR", "CHANGE", "SILVICULTURE_COMMENT");
    });
  }

  @Test
  void changeResetsTheCommentDateAndChecksTheRevision() {
    when(dao.linked(any(), eq("GENERAL"), eq(5L))).thenReturn(true);
    when(jdbc.update(anyString(), any(SqlParameterSource.class))).thenReturn(1);
    when(dao.comment(5L)).thenReturn(List.of(Map.of("COMMENT_DATE", "2024-05-01", "UPDATE_USERID", "IDIR\\JSMITH",
        "COMMENT_TEXT", "x", "REVISION_COUNT", 4)));
    service.save(42L, 5L, open("GENERAL", 3L, "x"), USER);
    verify(jdbc).update(eq("UPDATE the.silviculture_comment SET comment_date = SYSDATE,"
        + " silv_comment_source_code = :v0, silv_comment_type_code = :v1, comment_text = :v2,"
        + " update_userid = :updateUserid, update_timestamp = SYSDATE, revision_count = revision_count + 1"
        + " WHERE silviculture_comment_id = :w3 AND revision_count = :revisionCount"), any(SqlParameterSource.class));
  }

  @Test
  void deleteRemovesTheLinkThenTheComment() {
    when(dao.deleteLink(any(), eq("GENERAL"), eq(5L))).thenReturn(1);
    when(dao.deleteComment(5L)).thenReturn(1);
    service.delete(42L, CommentOwner.opening(42L), "GENERAL", 5L, USER);
    InOrder o = inOrder(dao);
    o.verify(dao).deleteLink(any(), eq("GENERAL"), eq(5L));
    o.verify(dao).deleteComment(5L);
  }

  @Test
  void deleteOfAnAlreadyRemovedCommentIsRecordModified() {
    when(dao.deleteLink(any(), eq("GENERAL"), eq(5L))).thenReturn(0);
    assertThatThrownBy(() -> service.delete(42L, CommentOwner.opening(42L), "GENERAL", 5L, USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.usr.database.record.modified2"));
    verify(dao, never()).deleteComment(anyLong());
  }

  @Test
  void suDeleteWithoutTheUnitIsTheLegacyMissingKey() {
    CommentOwner su = new CommentOwner("SU", 42L, null, null, null, null);
    when(dao.commentTypeSourceXref("SU", "GENERAL")).thenReturn("SU");
    assertThatThrownBy(() -> service.delete(42L, su, "GENERAL", 5L, USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.usr.database.missing"));
  }
}
