package ca.bc.gov.nrs.results.api.admin.treatmentregime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.stocking.common.ValidateBgc;
import ca.bc.gov.nrs.results.api.search.bgc.BecFields;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** RESULTS530 save / delete paths (RESULTS_530_TREATMENT_REGIME.SAVE / REMOVE). */
class Trt530ServiceTest {

  private static final UserContext DIST = new UserContext("IDIR\\D", "RESULTS_UPDATE", true, 10L, "D", "", "");
  private static final BecFields BEC = new BecFields("idf", "dk", "", "", "", "", "");
  private static final BecFields CANON = new BecFields("IDF", "dk", "", "", "", "", "");

  private Trt530Dao dao;
  private ValidateBgc bgc;
  private Trt530Service s;

  @BeforeEach
  void setUp() {
    dao = mock(Trt530Dao.class);
    bgc = mock(ValidateBgc.class);
    s = new Trt530Service(dao, bgc);
    when(bgc.validate(any())).thenReturn(CANON);
    when(dao.list(anyLong())).thenReturn(List.of());
  }

  private static String key(Throwable e) {
    return ((BusinessRuleException) e).getViolations().get(0).key();
  }

  @Test
  void addInsertsInTheListOrgUnitWithTheCanonicalBec() {
    Trt530List l = s.save(new Trt530SaveRequest(null, null, 10L, " Regime A ", BEC), DIST, false);
    verify(dao).insert("Regime A", 10L, CANON, DIST);
    assertThat(l.orgUnitNo()).isEqualTo(10L);
    assertThat(l.canMaintain()).isTrue();
  }

  @Test
  void addInAnotherDistrictIsRefusedForADistrictUser() {
    assertThatThrownBy(() -> s.save(new Trt530SaveRequest(null, null, 11L, "R", BEC), DIST, false))
        .satisfies(e -> assertThat(key(e)).isEqualTo("results.error.forbidden"));
    verify(dao, never()).insert(any(), anyLong(), any(), any());
  }

  @Test
  void licenseesCanNeverEdit() {
    UserContext lic = new UserContext("BCEID\\L", "RESULTS_UPDATE", false, null, "", "00010001", "00");
    assertThatThrownBy(() -> s.save(new Trt530SaveRequest(null, null, 10L, "R", BEC), lic, true))
        .satisfies(e -> assertThat(key(e)).isEqualTo("results.error.forbidden"));
  }

  @Test
  void changeUsesTheStoredOrgUnitAndTheRevision() {
    when(dao.orgUnitOf(5L)).thenReturn(10L);
    s.save(new Trt530SaveRequest(5L, 3L, 99L, "R", BEC), DIST, false);
    verify(dao).update(5L, 3L, "R", 10L, CANON, DIST);
  }

  @Test
  void changeOfADeletedRegimeIsRecordModified() {
    when(dao.orgUnitOf(5L)).thenReturn(null);
    assertThatThrownBy(() -> s.save(new Trt530SaveRequest(5L, 3L, 10L, "R", BEC), DIST, false))
        .satisfies(e -> assertThat(key(e)).isEqualTo("results.web.usr.database.record.modified2"));
  }

  @Test
  void formRulesStopBeforeThePackage() {
    assertThatThrownBy(() -> s.save(new Trt530SaveRequest(null, null, 10L, "", BEC), DIST, false))
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations()).extracting(RuleViolation::args)
            .containsExactly(List.of("Name")));
  }

  @Test
  void deleteRefusedWhileActivitiesExist() {
    when(dao.orgUnitOf(5L)).thenReturn(10L);
    when(dao.activityCount(5L)).thenReturn(1L);
    assertThatThrownBy(() -> s.delete(5L, new Trt530DeleteRequest(1L), DIST, false))
        .satisfies(e -> assertThat(key(e)).isEqualTo("results.web.usr.database.record.treatmentRegimeChildrenExist"));
    verify(dao, never()).delete(anyLong(), anyLong());
  }

  @Test
  void deleteWithTheRevision() {
    when(dao.orgUnitOf(5L)).thenReturn(10L);
    assertThat(s.delete(5L, new Trt530DeleteRequest(4L), DIST, false)).isEqualTo(10L);
    verify(dao).delete(5L, 4L);
  }

  @Test
  void listNeedsAnOrgUnit() {
    assertThatThrownBy(() -> s.list(null, DIST, false))
        .satisfies(e -> assertThat(key(e)).isEqualTo("sil.error.usr.required"));
    assertThat(s.list(11L, DIST, false).canMaintain()).isFalse();
  }
}
