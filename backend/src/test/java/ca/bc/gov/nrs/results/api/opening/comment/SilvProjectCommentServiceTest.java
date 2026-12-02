package ca.bc.gov.nrs.results.api.opening.comment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.security.ResultsAccessGuard;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/** RESULTS131/132 for project comments (source PROJ, from RESULTS525). */
class SilvProjectCommentServiceTest {

  private static final UserContext USER = new UserContext("IDIR\\JSMITH", null, true, 10L, "D", "", "");
  private static final CommentHeader PROJECT = new CommentHeader("DCK - Chilliwack", "00012345", "", "ACME", "", "",
      "", "", "", "", "Planned", "", "", "PL2004DCK0001");

  private final CommentDao dao = mock(CommentDao.class);
  private final TombstoneService tombstone = mock(TombstoneService.class);
  private final ResultsAccessGuard guard = mock(ResultsAccessGuard.class);
  private final CommentService comments =
      new CommentService(dao, tombstone, guard, mock(NamedParameterJdbcTemplate.class));
  private final SilvProjectCommentService service = new SilvProjectCommentService(comments, dao);

  @BeforeEach
  void setUp() {
    when(dao.projectHeader(5L)).thenReturn(List.of(PROJECT));
    when(dao.lockedStatusDescriptions()).thenReturn(List.of("Retired", "Amalgamate"));
    when(dao.commentTypeSourceXref(anyString(), anyString())).thenReturn(null);
    when(dao.commentTypeSourceXref("PROJ", "GENERAL")).thenReturn("PROJ");
    when(dao.typeDescription("GENERAL")).thenReturn(List.of("General"));
    when(dao.nextCommentId()).thenReturn(900L);
    when(dao.linked(any(), any(), anyLong())).thenReturn(true);
    when(dao.comment(900L)).thenReturn(List.of(Map.of("COMMENT_DATE", "2024-01-02", "UPDATE_USERID", "IDIR\\JSMITH",
        "COMMENT_TEXT", "Hello", "REVISION_COUNT", 1)));
  }

  private static String key(Throwable e) {
    return ((BusinessRuleException) e).getViolations().get(0).key();
  }

  @Test
  void listUsesTheProjectHeaderAndNoOpeningSecurity() {
    CommentViews.ListView v = service.list(5L, null, USER);
    assertThat(v.header().projectId()).isEqualTo("PL2004DCK0001");
    assertThat(v.source()).isEqualTo("PROJ");
    verify(dao).list(eq(new CommentOwner("PROJ", null, null, null, null, 5L)), eq(null));
    verifyNoInteractions(tombstone, guard);
  }

  @Test
  void anUnknownProjectIsRecordInvalid() {
    when(dao.projectHeader(6L)).thenReturn(List.of());
    assertThatThrownBy(() -> service.list(6L, null, USER))
        .satisfies(e -> assertThat(key(e)).isEqualTo("results.web.usr.database.record.invalid"));
  }

  @Test
  void addInsertsTheCommentAndItsProjectLink() {
    CommentViews.Detail d = service.save(5L, null,
        new CommentViews.SaveRequest("PROJ", "GENERAL", null, null, null, null, "Hello"), USER);
    verify(dao).insertComment(900L, "PROJ", "GENERAL", "Hello", USER);
    verify(dao).insertLink(new CommentOwner("PROJ", null, null, null, null, 5L), "GENERAL", 900L);
    assertThat(d.commentId()).isEqualTo(900L);
    verifyNoInteractions(guard);
  }

  @Test
  void aTypeNotAllowedForProjectsIsRefused() {
    assertThatThrownBy(() -> service.save(5L, null,
        new CommentViews.SaveRequest("PROJ", "STOCKING", null, null, null, null, "x"), USER))
        .satisfies(e -> assertThat(key(e)).isEqualTo("results.error.forbidden"));
    assertThatThrownBy(() -> service.newComment(5L, "SILV", USER))
        .satisfies(e -> assertThat(key(e)).isEqualTo("results.web.error.invalid.value"));
    verify(dao, never()).insertComment(anyLong(), any(), any(), any(), any());
  }

  @Test
  void deleteNeedsTheProjectLink() {
    when(dao.deleteLink(any(), any(), anyLong())).thenReturn(0);
    assertThatThrownBy(() -> service.delete(5L, "GENERAL", 900L, USER))
        .satisfies(e -> assertThat(key(e)).isEqualTo("results.web.usr.database.record.modified2"));
    verify(dao, never()).deleteComment(anyLong());
  }
}
