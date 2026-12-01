package ca.bc.gov.nrs.results.api.admin.treatmentregime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.activity.AtuColumn;
import ca.bc.gov.nrs.results.api.opening.activity.AtuDao;
import ca.bc.gov.nrs.results.api.opening.activity.AtuDraft;
import ca.bc.gov.nrs.results.api.opening.activity.AtuPa;
import ca.bc.gov.nrs.results.api.opening.activity.AtuStore;
import ca.bc.gov.nrs.results.api.opening.activity.AtuValidator;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport.OpeningWriteContext;
import ca.bc.gov.nrs.results.api.opening.write.TombstoneKeyCheck;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

/** RESULTS_531_TRMT_REG_ACT.copy through the RESULTS_ATU core (docs/activities.md §4 "531 COPY"). */
class Trt531CopyServiceTest {

  private static final UserContext USER = new UserContext("IDIR\\D", "RESULTS_UPDATE", true, 10L, "D", "", "");
  private static final long OPENING = 42L;
  private static final Trt531Dao.Header HEADER = new Trt531Dao.Header(5L, "Regime", 1817L, "DCK", "IDF", "", "", "",
      "", "", "", 2L);
  private static final Trt531Dao.Row BR = new Trt531Dao.Row(7L, 5L, 0, "BR", "", "", "FG", "", "", 1L, null);
  private static final Trt531Dao.Row PL = new Trt531Dao.Row(8L, 5L, 2, "PL", "PL", "CA", "FG", "", "", 1L, null);

  private Trt531Dao dao;
  private AtuDao atuDao;
  private AtuValidator validator;
  private AtuStore store;
  private OpeningWriteSupport writes;
  private Trt531CopyService s;

  @BeforeEach
  void setUp() {
    dao = mock(Trt531Dao.class);
    atuDao = mock(AtuDao.class);
    validator = mock(AtuValidator.class);
    store = mock(AtuStore.class);
    writes = mock(OpeningWriteSupport.class);
    s = new Trt531CopyService(dao, atuDao, validator, store, writes,
        Clock.fixed(LocalDate.of(2026, 11, 30).atStartOfDay(ZoneId.systemDefault()).toInstant(),
            ZoneId.systemDefault()));
    status("APP");
    when(dao.header(5L)).thenReturn(HEADER);
    when(dao.activities(5L)).thenReturn(List.of(BR, PL));
    when(dao.activitiesForCopy(5L)).thenReturn(List.of(BR, PL));
    when(dao.disturbance(OPENING)).thenReturn(new Trt531Dates.Disturbance(LocalDate.of(2019, 1, 1),
        LocalDate.of(2019, 6, 30)));
    when(dao.narArea(OPENING)).thenReturn(new BigDecimal("12.3"));
    when(atuDao.unitOfMeasure("PL", "PL", "CA")).thenReturn("HA");
    when(validator.validate(any())).thenReturn(List.of());
    when(store.add(any(), eq(USER))).thenReturn(100L, 101L);
  }

  private void status(String st) {
    when(writes.begin(eq(OPENING), any(), eq(USER))).thenReturn(new OpeningWriteContext(OPENING, st, 3L, USER));
  }

  private static String key(Throwable e) {
    return ((BusinessRuleException) e).getViolations().get(0).key();
  }

  @Test
  void eachRegimeActivityBecomesAPlannedActivityThroughTheCore() {
    Trt531Requests.CopyResult r = s.copy(OPENING, new Trt531Requests.Copy(5L, "", ""), USER);
    assertThat(r.activityTreatmentUnitIds()).containsExactly(100L, 101L);
    ArgumentCaptor<AtuDraft> c = ArgumentCaptor.forClass(AtuDraft.class);
    verify(store, times(2)).add(c.capture(), eq(USER));
    AtuDraft pl = c.getAllValues().get(1);
    assertThat(pl.value(AtuColumn.ORG_UNIT_NO)).isEqualTo(1817L);
    assertThat(pl.value(AtuColumn.OPENING_ID)).isEqualTo(OPENING);
    assertThat(pl.silvBaseCode()).isEqualTo("PL");
    assertThat(pl.value(AtuColumn.RESULTS_IND)).isEqualTo("N");
    assertThat(pl.value(AtuColumn.SILV_ACTIVITY_MEASUREMENT_CODE)).isEqualTo("HA");
    assertThat(pl.pa(AtuPa.TECHNIQUE_CODE)).isEqualTo("PL");
    assertThat(pl.pa(AtuPa.METHOD_CODE)).isEqualTo("CA");
    assertThat(pl.pa(AtuPa.OBJECTIVE_CODE_1)).isEqualTo("FG");
    assertThat(pl.pa(AtuPa.COMPLETION_DATE)).isEqualTo(LocalDate.of(2021, 6, 30));
    assertThat(((BigDecimal) pl.pa(AtuPa.TREATMENT_AMOUNT))).isEqualByComparingTo("12.3");
    assertThat(pl.isPlanned()).isTrue();
    assertThat(pl.revisionCount()).isEqualTo(1L);
    AtuDraft br = c.getAllValues().get(0);
    assertThat(br.pa(AtuPa.TECHNIQUE_CODE)).isNull();
    assertThat(br.pa(AtuPa.COMPLETION_DATE)).isEqualTo(LocalDate.of(2019, 6, 30));
  }

  @Test
  void runsInsideTheOpeningWriteTemplateWithTheOpeningAsKey() {
    s.copy(OPENING, new Trt531Requests.Copy(5L, "", ""), USER);
    ArgumentCaptor<TombstoneKeyCheck> kc = ArgumentCaptor.forClass(TombstoneKeyCheck.class);
    InOrder o = inOrder(writes, validator, store);
    o.verify(writes).begin(eq(OPENING), kc.capture(), eq(USER));
    o.verify(validator).validate(any());
    o.verify(store).add(any(), eq(USER));
    assertThat(kc.getValue().openingId()).isEqualTo(OPENING);
    assertThat(kc.getValue().loaded().openingId()).isEqualTo("42");
  }

  @Test
  void overrideDateIsTheBase() {
    s.copy(OPENING, new Trt531Requests.Copy(5L, "2020-02-29", "2020-02-29"), USER);
    ArgumentCaptor<AtuDraft> c = ArgumentCaptor.forClass(AtuDraft.class);
    verify(store, times(2)).add(c.capture(), eq(USER));
    assertThat(c.getAllValues().get(1).pa(AtuPa.COMPLETION_DATE)).isEqualTo(LocalDate.of(2022, 2, 28));
  }

  @Test
  void td9OverrideMustMatchTheLastRecalculation() {
    assertThatThrownBy(() -> s.copy(OPENING, new Trt531Requests.Copy(5L, "2020-01-01", ""), USER))
        .satisfies(e -> assertThat(key(e)).isEqualTo("results.web.error.usr.regime.copy.error"));
    verifyNoInteractions(writes, store);
  }

  @Test
  void noDatesAtAllIsTheRegimeDateError() {
    when(dao.disturbance(OPENING)).thenReturn(Trt531Dates.Disturbance.NONE);
    assertThatThrownBy(() -> s.copy(OPENING, new Trt531Requests.Copy(5L, "", ""), USER))
        .satisfies(e -> assertThat(key(e)).isEqualTo("results.web.error.usr.regime.date.error"));
    verify(store, never()).add(any(), any());
  }

  @Test
  void retiredOrAmalgamatedOpeningsAreLocked() {
    status("AMG");
    assertThatThrownBy(() -> s.copy(OPENING, new Trt531Requests.Copy(5L, "", ""), USER))
        .satisfies(e -> assertThat(key(e)).isEqualTo("results.error.forbidden"));
    verify(store, never()).add(any(), any());
  }

  @Test
  void errorsOfAllActivitiesAccumulateAndNothingIsKept() {
    when(validator.validate(any())).thenReturn(
        List.of(RuleViolation.error("results.web.usr.database.record.BaseObj")),
        List.of(RuleViolation.error("results.web.usr.database.record.BaseTechMthd")));
    assertThatThrownBy(() -> s.copy(OPENING, new Trt531Requests.Copy(5L, "", ""), USER))
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations()).extracting(RuleViolation::key)
            .containsExactly("results.web.usr.database.record.BaseObj",
                "results.web.usr.database.record.BaseTechMthd"));
    verify(store, never()).add(any(), any());
  }
}
