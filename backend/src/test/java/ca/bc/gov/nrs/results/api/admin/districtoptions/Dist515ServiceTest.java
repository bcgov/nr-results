package ca.bc.gov.nrs.results.api.admin.districtoptions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.codes.CodeEntry;
import ca.bc.gov.nrs.results.api.codes.CodeListService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;

/** RESULTS515 Go / Save (RESULTS_DISTRICT_OPTIONS GET / SAVE -> ADD / CHANGE) and the server-side access fence. */
class Dist515ServiceTest {

  static final UserContext DIST = new UserContext("IDIR\\D", "RESULTS_APPROVAL", true, 10L, "D", "", "");
  static final UserContext HQ = new UserContext("IDIR\\SA", "RESULTS_SYSTEM_ADMIN", true, 1L, "H", "", "");

  Dist515Dao dao;
  CodeListService codes;
  Dist515Service s;

  @BeforeEach
  void setUp() {
    dao = mock(Dist515Dao.class);
    codes = mock(CodeListService.class);
    s = new Dist515Service(dao, codes);
    when(codes.list(eq(Dist515Service.ORG_LIST), anyString())).thenReturn(List.of(
        new CodeEntry("10", "DCK - Chilliwack", null, null), new CodeEntry("11", "DSQ - Sea to Sky", null, null)));
    when(dao.orgUnit(anyLong())).thenReturn(new String[] {"DCK", "Chilliwack"});
    when(dao.profile(10L)).thenReturn(new Object[] {"Y", "inbox@gov.bc.ca", 4L});
  }

  static RuleViolation first(Throwable e) {
    return ((BusinessRuleException) e).getViolations().get(0);
  }

  @Test
  void contextDefaultsToTheUsersOrgUnit() {
    Dist515Context c = s.context(DIST, false);
    assertThat(c.defaultOrgUnitNo()).isEqualTo(10L);
    assertThat(c.canSelectDistrict()).isFalse();
    assertThat(c.orgUnits()).hasSize(2);
    verify(codes).list(Dist515Service.ORG_LIST, "10");
    assertThat(s.context(HQ, true).canSelectDistrict()).isTrue();
  }

  @Test
  void goReadsTheProfile() {
    Dist515Options o = s.get(10L, DIST, false);
    assertThat(o).isEqualTo(new Dist515Options(10L, "DCK", "Chilliwack", "Y", "inbox@gov.bc.ca", 4L, true));
  }

  @Test
  void goWithoutAProfileRowGivesBlankOptions() {
    when(dao.profile(10L)).thenReturn(null);
    assertThat(s.get(10L, DIST, false)).isEqualTo(new Dist515Options(10L, "DCK", "Chilliwack", "", "", null, true));
  }

  @Test
  void anExpiredOrgUnitComesBackBlankWithoutAMessage() {
    when(dao.orgUnit(10L)).thenReturn(null);
    assertThat(s.get(10L, DIST, false)).isEqualTo(Dist515Options.none());
  }

  @Test
  void goRequiresADistrict() {
    assertThatThrownBy(() -> s.get(null, DIST, false))
        .satisfies(e -> assertThat(first(e).key()).isEqualTo("sil.error.usr.required"));
  }

  @Test
  void aDistrictUserMayOnlyUseTheirOwnDistrict() {
    assertThatThrownBy(() -> s.get(11L, DIST, false))
        .satisfies(e -> assertThat(first(e).key()).isEqualTo("results.error.forbidden"));
    assertThatThrownBy(() -> s.save(new Dist515SaveRequest(11L, 11L, "Y", "", 1L), DIST, false))
        .satisfies(e -> assertThat(first(e).key()).isEqualTo("results.error.forbidden"));
    verify(dao, never()).update(anyLong(), anyLong(), any(), any(), any());
  }

  @Test
  void aSystemAdminMayUseAnyDistrictOfTheirDropDown() {
    assertThat(s.get(11L, HQ, true).canSave()).isTrue();
    assertThatThrownBy(() -> s.get(99L, HQ, true))
        .satisfies(e -> assertThat(first(e).key()).isEqualTo("results.error.forbidden"));
  }

  @Test
  void saveWithoutRevisionAddsTheRow() {
    s.save(new Dist515SaveRequest(10L, 10L, "Y", "", null), DIST, false);
    verify(dao).insert(10L, "Y", "", DIST);
  }

  @Test
  void aConcurrentAddIsTheLegacyDuplicateMessage() {
    doThrow(new DuplicateKeyException("RDP_PK")).when(dao).insert(anyLong(), any(), any(), any());
    assertThatThrownBy(() -> s.save(new Dist515SaveRequest(10L, 10L, "N", "", null), DIST, false))
        .satisfies(e -> {
          assertThat(first(e).key()).isEqualTo("results.web.usr.database.record.duplicate");
          assertThat(first(e).args()).containsExactly("results_district_options", "ADD", "RESULTS_DISTRICT_PROFILE");
        });
  }

  @Test
  void saveWithRevisionChangesTheRowAndRereads() {
    Dist515Options o = s.save(new Dist515SaveRequest(10L, 10L, null, "x@y.ca", 4L), DIST, false);
    verify(dao).update(10L, 4L, "N", "x@y.ca", DIST);
    assertThat(o.revisionCount()).isEqualTo(4L);
  }

  @Test
  void saveRulesReportTogether() {
    assertThatThrownBy(() -> s.save(new Dist515SaveRequest(11L, 10L, "Y", "bad", 4L), DIST, false))
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations()).extracting(RuleViolation::key)
            .containsExactly("results.web.error.user.keychanged.generic", "results.web.error.invalidEmailFormat"));
    assertThatThrownBy(() -> s.save(new Dist515SaveRequest(10L, null, "Y", "", null), DIST, false))
        .satisfies(e -> assertThat(first(e).key()).isEqualTo("sil.error.usr.required"));
    verify(dao, never()).insert(anyLong(), any(), any(), any());
  }
}
