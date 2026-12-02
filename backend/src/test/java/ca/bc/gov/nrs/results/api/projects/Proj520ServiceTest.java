package ca.bc.gov.nrs.results.api.projects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.struct.v1.PagedResult;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/** RESULTS520 handleGet messages and the Clear / lookup defaults. */
class Proj520ServiceTest {

  private final SilvProjectListDao dao = mock(SilvProjectListDao.class);
  private final Proj520Service s = new Proj520Service(dao, mock(NamedParameterJdbcTemplate.class),
      new StaticMessageSource());

  private static Proj520Request byId(String id) {
    return new Proj520Request(id, "", "", "", "START", "", "", "", "", "", "");
  }

  @Test
  void aFullIdWarnsThatOtherCriteriaAreIgnoredAndNoRowsSaysSo() {
    when(dao.search(any())).thenReturn(List.of());
    PagedResult<SilvProjectRow> r = s.search(byId("PL2004DCR0001"));
    assertThat(r.messages()).extracting(UiMessage::text).containsExactly(
        "Full Project Id has been provided. All other search criteria will be ignored.", "No records found.");
  }

  @Test
  void everyRowOnOnePage() {
    SilvProjectRow row = new SilvProjectRow(1, "PL2004DCR001", "", "", "", "", "PLN", "", "", "0");
    when(dao.search(any())).thenReturn(List.of(row, row));
    PagedResult<SilvProjectRow> r = s.search(byId("PL2004DCR001"));
    // 12 characters: a complete key, but legacy warned only at 13.
    assertThat(r.messages()).isEmpty();
    assertThat(r.size()).isEqualTo(2);
    assertThat(r.totalElements()).isEqualTo(2);
  }

  @Test
  void defaultsAreTheDistrictAndPlanned() {
    assertThat(s.defaults(new UserContext("IDIR\\D", null, true, 10L, "D", "", "")))
        .isEqualTo(new Proj520Defaults("10", "PLN"));
    assertThat(s.defaults(new UserContext("IDIR\\R", null, true, 3L, "R", "", "")))
        .isEqualTo(new Proj520Defaults("", "PLN"));
  }
}
