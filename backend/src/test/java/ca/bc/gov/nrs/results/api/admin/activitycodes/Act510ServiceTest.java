package ca.bc.gov.nrs.results.api.admin.activitycodes;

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
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.dao.DuplicateKeyException;

/** RESULTS510 Go / Save paths (RESULTS_510_ACTIVITY_MAINT.GET / SAVE -> ADD / CHANGE). */
class Act510ServiceTest {

  static final UserContext SA = new UserContext("IDIR\\SA", "RESULTS_SYSTEM_ADMIN", true, 1L, "H", "", "");
  static final Act510Xref ROW = new Act510Xref(7L, "OL", "XT", "", "HA", "1.5", "Old / Old tech", 3L);

  Act510Dao dao;
  CodeListService codes;
  ConcurrentMapCacheManager caches;
  Act510Service s;

  @BeforeEach
  void setUp() {
    dao = mock(Act510Dao.class);
    codes = mock(CodeListService.class);
    caches = new ConcurrentMapCacheManager("codeLists");
    s = new Act510Service(dao, codes, caches, Clock.fixed(Instant.parse("2026-11-30T12:00:00Z"), ZoneOffset.UTC));
    when(codes.list(Act510Service.BASE)).thenReturn(List.of(new CodeEntry("PL", "", null, null),
        new CodeEntry("OL", "", "1900-01-01", "2000-01-01")));
    when(codes.list(Act510Service.TECHNIQUE)).thenReturn(List.of(new CodeEntry("CA", "", null, null),
        new CodeEntry("XT", "", "1900-01-01", "2000-01-01")));
    when(codes.list(Act510Service.METHOD)).thenReturn(List.of(new CodeEntry("HAND", "", null, null)));
    when(codes.list(Act510Service.UOM)).thenReturn(List.of(new CodeEntry("HA", "", null, null)));
    when(dao.list(anyString(), anyString())).thenReturn(List.of(ROW));
  }

  static String key(Throwable e) {
    return ((BusinessRuleException) e).getViolations().get(0).key();
  }

  @Test
  void goRequiresABase() {
    assertThatThrownBy(() -> s.list("", null)).satisfies(e -> assertThat(key(e)).isEqualTo("sil.error.usr.required"));
    assertThat(s.list("PL", null).rows()).containsExactly(ROW);
    verify(dao).list("PL", "");
  }

  @Test
  void addInsertsAndRereadsTheCriteriaAndEvictsTheXrefLists() {
    caches.getCache("codeLists").put("results.lookup.baseTechMethXref", List.of());
    caches.getCache("codeLists").put("results.lookup.baseCodes", List.of());
    Act510List l = s.save(new Act510SaveRequest(null, null, "PL", "CA", "HAND", "HA", "12.345", "PL", "CA"), SA);
    verify(dao).insert("PL", "CA", "HAND", "HA", new BigDecimal("12.35"), SA);
    verify(dao).list("PL", "CA");
    assertThat(l.rows()).containsExactly(ROW);
    assertThat(caches.getCache("codeLists").get("results.lookup.baseTechMethXref")).isNull();
    assertThat(caches.getCache("codeLists").get("results.lookup.baseCodes")).isNotNull();
  }

  @Test
  void addOfAnExistingComboIsADuplicate() {
    when(dao.comboExists("PL", "", "")).thenReturn(true);
    assertThatThrownBy(() -> s.save(new Act510SaveRequest(null, null, "PL", "", "", "HA", "1", "PL", ""), SA))
        .satisfies(e -> assertThat(key(e)).isEqualTo("results.web.usr.database.record.duplicate.combo"));
    verify(dao, never()).insert(any(), any(), any(), any(), any(), any());
  }

  @Test
  void aConcurrentAddHitsTheUniqueKey() {
    doThrow(new DuplicateKeyException("SAX_UK")).when(dao).insert(any(), any(), any(), any(), any(), any());
    assertThatThrownBy(() -> s.save(new Act510SaveRequest(null, null, "PL", "", "", "HA", "1", "PL", ""), SA))
        .satisfies(e -> assertThat(key(e)).isEqualTo("results.web.usr.database.record.duplicate.combo"));
  }

  @Test
  void formErrorsStopTheSave() {
    assertThatThrownBy(() -> s.save(new Act510SaveRequest(null, null, "PL", "", "HAND", "HA", "1", "PL", ""), SA))
        .satisfies(e -> assertThat(key(e)).isEqualTo("sil.error.usr.mandatory"));
    verify(dao, never()).comboExists(any(), any(), any());
  }

  @Test
  void changeUpdatesOnlyTheCostOfTheStoredRowWithExpiredCodesExempt() {
    when(dao.find(7L)).thenReturn(ROW);
    // Posted codes are ignored (the selects were disabled); the stored expired OL / XT are exempt.
    s.save(new Act510SaveRequest(7L, 3L, "PL", "CA", "HAND", "HA", "2", "OL", ""), SA);
    verify(dao).updateCost(7L, 3L, new BigDecimal("2.00"), SA);
    verify(dao, never()).comboExists(any(), any(), any());
  }

  @Test
  void changeOfAVanishedRowOrWithoutRevisionIsModified2() {
    assertThatThrownBy(() -> s.save(new Act510SaveRequest(8L, 1L, "PL", "", "", "HA", "1", "PL", ""), SA))
        .satisfies(e -> assertThat(key(e)).isEqualTo("results.web.usr.database.record.modified2"));
    when(dao.find(7L)).thenReturn(ROW);
    assertThatThrownBy(() -> s.save(new Act510SaveRequest(7L, null, "", "", "", "", "1", "PL", ""), SA))
        .satisfies(e -> assertThat(key(e)).isEqualTo("results.web.usr.database.record.modified2"));
    verify(dao, never()).updateCost(anyLong(), anyLong(), any(), any());
  }

  @Test
  void saveWithoutCriteriaListsNothing() {
    Act510List l = s.save(new Act510SaveRequest(null, null, "PL", "", "", "HA", "1", "", ""), SA);
    assertThat(l.rows()).isEmpty();
    verify(dao, never()).list(eq(""), any());
  }
}
