package ca.bc.gov.nrs.results.api.inbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.inbox.approval.InboxPreApproval.Preview;
import ca.bc.gov.nrs.results.api.inbox.approval.PreviewKey;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class PreviewPreApprovalServiceTest {

  private final PreviewDao dao = mock(PreviewDao.class);
  private final PreviewPreApprovalService service = new PreviewPreApprovalService(dao);
  private static final UserContext USER = new UserContext("IDIR\\P", "RESULTS_PREVIEW", true, 5L, "D", "", "");
  private static final Preview ROW = new Preview(7L, "IDIR\\P", LocalDateTime.now(), "ok", 1L);

  @Test
  void addInsertsWhenNoneExists() {
    when(dao.byKey(any())).thenReturn(List.of());
    when(dao.insert(any(), any(), anyString())).thenReturn(9L);
    assertThat(service.preApprove(PreviewKey.amendment(1, 2), "fine", USER)).isEqualTo(9L);
    verify(dao).insert(PreviewKey.amendment(1, 2), "fine", "IDIR\\P");
  }

  @Test
  void blankCommentIsNull() {
    when(dao.byKey(any())).thenReturn(List.of());
    service.preApprove(PreviewKey.standards(3), "", USER);
    verify(dao).insert(PreviewKey.standards(3), null, "IDIR\\P");
  }

  @Test
  void existingRowIsAlreadyPreApproved() {
    when(dao.byKey(any())).thenReturn(List.of(ROW, ROW));
    assertThatThrownBy(() -> service.preApprove(PreviewKey.relief(4), "x", USER))
        .isInstanceOfSatisfying(BusinessRuleException.class, e -> assertThat(e.getViolations().get(0).key())
            .isEqualTo("results.web.usr.database.record.already_preapproved"));
    verify(dao, never()).insert(any(), any(), anyString());
  }

  @Test
  void commentLongerThanTheColumnIsRefused() {
    assertThatThrownBy(() -> service.preApprove(PreviewKey.amalgamation(4), "x".repeat(2001), USER))
        .isInstanceOfSatisfying(BusinessRuleException.class, e -> assertThat(e.getViolations().get(0).key())
            .isEqualTo("results.web.error.invalid.length"));
  }

  @Test
  void findIsOneOrNoneOrTooMany() {
    when(dao.byKey(PreviewKey.standards(1))).thenReturn(List.of());
    when(dao.byKey(PreviewKey.standards(2))).thenReturn(List.of(ROW));
    when(dao.byKey(PreviewKey.standards(3))).thenReturn(List.of(ROW, ROW));
    assertThat(service.find(PreviewKey.standards(1))).isEmpty();
    assertThat(service.find(PreviewKey.standards(2))).contains(ROW);
    assertThatThrownBy(() -> service.find(PreviewKey.standards(3))).isInstanceOf(BusinessRuleException.class);
  }

  @Test
  void byIdMissingIsTheLegacyInvalidKey() {
    when(dao.byId(1L)).thenReturn(List.of());
    assertThatThrownBy(() -> service.byId(1L)).isInstanceOfSatisfying(BusinessRuleException.class,
        e -> assertThat(e.getViolations().get(0).args()).containsExactly("RESULTS_INBOX_PREVIEW_PKG", "ADD",
            "RESULTS_INBOX_PREVIEW"));
  }

  @Test
  void keyMustNameOneType() {
    assertThatThrownBy(() -> service.find(new PreviewKey(null, null, null, null, null)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> service.find(new PreviewKey(1L, null, null, null, null)))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
