package ca.bc.gov.nrs.results.api.admin.treatmentregime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.codes.CodeListService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.opening.activity.AtuDao;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** RESULTS531 GET / Date / SAVE / REMOVE_ITEM. */
class Trt531ServiceTest {

  private static final UserContext DIST = new UserContext("IDIR\\D", "RESULTS_UPDATE", true, 10L, "D", "", "");
  private static final Trt531Dao.Header HEADER = new Trt531Dao.Header(5L, "Regime", 10L, "DCK - Chilliwack", "IDF",
      "dk", "", "", "", "", "", 2L);

  private Trt531Dao dao;
  private AtuDao atu;
  private CodeListService codes;
  private Trt531Service s;

  @BeforeEach
  void setUp() {
    dao = mock(Trt531Dao.class);
    atu = mock(AtuDao.class);
    codes = mock(CodeListService.class);
    s = new Trt531Service(dao, atu, codes,
        Clock.fixed(LocalDate.of(2026, 11, 30).atStartOfDay(ZoneId.systemDefault()).toInstant(),
            ZoneId.systemDefault()));
    when(dao.header(5L)).thenReturn(HEADER);
    when(dao.activities(5L)).thenReturn(List.of(new Trt531Dao.Row(7L, 5L, 2, "PL", "PL", "", "", "", "", 1L,
        new BigDecimal("1.5"))));
    when(dao.disturbance(42L)).thenReturn(Trt531Dates.Disturbance.NONE);
    when(codes.list(anyString())).thenReturn(List.of());
  }

  private static String key(Throwable e) {
    return ((BusinessRuleException) e).getViolations().get(0).key();
  }

  @Test
  void maintenanceModeHasNoPlannedDates() {
    Trt531Details d = s.details(5L, null, "2020-01-01", DIST, false);
    assertThat(d.activities().get(0).plannedDate()).isEmpty();
    assertThat(d.activities().get(0).estimatedUnitCost()).isEqualTo("$1.50");
    assertThat(d.canMaintain()).isTrue();
    assertThat(d.overrideActivationDate()).isEmpty();
  }

  @Test
  void copyModePlannedDateFromTheDisturbanceEnd() {
    when(dao.disturbance(42L)).thenReturn(new Trt531Dates.Disturbance(LocalDate.of(2019, 5, 1),
        LocalDate.of(2020, 2, 29)));
    Trt531Details d = s.details(5L, 42L, "", DIST, false);
    assertThat(d.disturbanceCompletionDate()).isEqualTo("2020-02-29");
    assertThat(d.activities().get(0).plannedDate()).isEqualTo("2022-02-28");
    assertThat(s.details(5L, 42L, "2021-01-31", DIST, false).activities().get(0).plannedDate())
        .isEqualTo("2023-01-31");
  }

  @Test
  void missingRegimeIsNoRecordsFound() {
    assertThatThrownBy(() -> s.details(6L, null, null, DIST, false))
        .satisfies(e -> assertThat(key(e)).isEqualTo("results.web.error.usr.noRecord"));
  }

  @Test
  void recalculateWithoutDisturbanceNeedsTheOverride() {
    assertThatThrownBy(() -> s.recalculate(5L, new Trt531Requests.Recalculate(42L, "", ""), DIST, false))
        .satisfies(e -> assertThat(key(e)).isEqualTo("results.web.error.usr.regime.date.error"));
    Trt531Details d = s.recalculate(5L, new Trt531Requests.Recalculate(42L, "2020-06-15", ""), DIST, false);
    assertThat(d.activities().get(0).plannedDate()).isEqualTo("2022-06-15");
    assertThat(d.overrideActivationDate()).isEqualTo("2020-06-15");
  }

  @Test
  void saveAddsAfterTheFormAndPackageRules() {
    when(atu.actXrefId("PL", "PL", null)).thenReturn(1L);
    s.saveActivity(5L, new Trt531Requests.ActivitySave(null, null, " 3", "PL", "PL", "", "", "", ""), DIST, false);
    verify(dao).insert(5L, 3, "PL", "PL", null, null, null, null, DIST);
  }

  @Test
  void saveInvalidCombinationIsThePackageError() {
    when(atu.actXrefId("PL", "XX", null)).thenReturn(null);
    assertThatThrownBy(() -> s.saveActivity(5L,
        new Trt531Requests.ActivitySave(null, null, "3", "PL", "XX", "", "", "", ""), DIST, false))
        .satisfies(e -> assertThat(key(e)).isEqualTo("results.web.usr.database.record.atvtyBaseTechMthd"));
    verify(dao, never()).insert(anyLong(), anyInt(), any(), any(), any(), any(), any(), any(), any());
  }

  @Test
  void saveUpdateScopedToTheRegimeWithTheRevision() {
    when(atu.actXrefId("PL", null, null)).thenReturn(1L);
    when(dao.activityRow(5L, 7L)).thenReturn(Map.of("SILV_BASE_CODE", "PL"));
    s.saveActivity(5L, new Trt531Requests.ActivitySave(7L, 1L, "4", "PL", "", "", "", "", ""), DIST, false);
    verify(dao).update(5L, 7L, 1L, 4, "PL", null, null, null, null, null, DIST);
  }

  @Test
  void saveOutsideTheDistrictIsRefused() {
    UserContext other = new UserContext("IDIR\\O", "RESULTS_UPDATE", true, 11L, "D", "", "");
    assertThatThrownBy(() -> s.saveActivity(5L,
        new Trt531Requests.ActivitySave(null, null, "3", "PL", "", "", "", "", ""), other, false))
        .satisfies(e -> assertThat(key(e)).isEqualTo("results.error.forbidden"));
    s.removeActivity(5L, 7L, new Trt531Requests.ActivityRemove(1L), other, true);
    verify(dao).delete(5L, 7L, 1L);
  }
}
