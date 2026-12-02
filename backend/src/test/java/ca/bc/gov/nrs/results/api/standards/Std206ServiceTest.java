package ca.bc.gov.nrs.results.api.standards;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import java.util.List;
import org.junit.jupiter.api.Test;

/** RESULTS206: rows in SU order, "No records found." when empty, the opening view check. */
class Std206ServiceTest {

  StandardsRegimeDao dao = mock(StandardsRegimeDao.class);
  TombstoneService tombstone = mock(TombstoneService.class);
  Std206Service service = new Std206Service(dao, tombstone);

  @Test
  void listsTheSusAndTheirRegimes() {
    when(dao.openingSus(42L)).thenReturn(List.of(new StandardsRegimeDao.OpeningSu(1L, 5L),
        new StandardsRegimeDao.OpeningSu(2L, null)));
    Std206Service.Std206List out = service.list(42L, StandardsRegimeButtonsTest.DISTRICT_10);
    assertThat(out.rows()).containsExactly(new Std206Service.Row(1L, 5L), new Std206Service.Row(2L, null));
    assertThat(out.messages()).isEmpty();
    verify(tombstone).requireViewable(42L, StandardsRegimeButtonsTest.DISTRICT_10);
  }

  @Test
  void noSusSaysNoRecordsFound() {
    when(dao.openingSus(42L)).thenReturn(List.of());
    assertThat(service.list(42L, StandardsRegimeButtonsTest.DISTRICT_10).messages())
        .containsExactly("No records found.");
  }
}
