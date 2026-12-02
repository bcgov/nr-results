package ca.bc.gov.nrs.results.api.parity.legacy;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.parity.legacy.Finding.Kind;
import ca.bc.gov.nrs.results.api.parity.legacy.TableEffects.Change;
import ca.bc.gov.nrs.results.api.parity.legacy.TableEffects.Snapshot;
import ca.bc.gov.nrs.results.api.parity.legacy.TableEffects.Table;
import ca.bc.gov.nrs.results.api.parity.legacy.TableEffects.Window;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class TableEffectsTest {

  static final Table CBOA = Table.of("THE.CUT_BLOCK_OPEN_ADMIN", "opening_id = :openingId", "CUT_BLOCK_OPEN_ADMIN_ID");
  static final Table EVENT = Table.of("THE.RESULTS_AUDIT_EVENT", "x", "RESULTS_AUDIT_EVENT_ID");
  static final Table DETAIL = Table.of("THE.RESULTS_AUDIT_DETAIL", "x", "RESULTS_AUDIT_DETAIL_ID")
      .ref("RESULTS_AUDIT_EVENT_ID", "THE.RESULTS_AUDIT_EVENT");
  static final List<Table> TABLES = List.of(CBOA, EVENT, DETAIL);

  static Map<String, String> m(String... kv) {
    Map<String, String> out = new LinkedHashMap<>();
    for (int i = 0; i < kv.length; i += 2) out.put(kv[i], kv[i + 1]);
    return out;
  }

  static Snapshot snap(List<Map<String, String>> cboa, List<Map<String, String>> events,
      List<Map<String, String>> details) {
    Map<String, Map<String, Map<String, String>>> t = new LinkedHashMap<>();
    t.put(CBOA.name(), TableEffects.keyRows(CBOA, cboa));
    t.put(EVENT.name(), TableEffects.keyRows(EVENT, events));
    t.put(DETAIL.name(), TableEffects.keyRows(DETAIL, details));
    return new Snapshot(t);
  }

  static final List<Map<String, String>> START = List.of(
      m("CUT_BLOCK_OPEN_ADMIN_ID", "1", "OPENING_PRIME_LICENCE_IND", "Y", "REVISION_COUNT", "3",
          "UPDATE_TIMESTAMP", "2019-01-01 00:00:00"),
      m("CUT_BLOCK_OPEN_ADMIN_ID", "2", "OPENING_PRIME_LICENCE_IND", "N", "REVISION_COUNT", "1",
          "UPDATE_TIMESTAMP", "2019-01-01 00:00:00"));

  /** The effect of a prime swap, with sequence ids from {@code eventId} and a run at {@code now}. */
  static Snapshot swapped(String eventId, String detailBase, LocalDateTime now, String newInd2) {
    String ts = now.toString().replace('T', ' ');
    return snap(List.of(
            m("CUT_BLOCK_OPEN_ADMIN_ID", "1", "OPENING_PRIME_LICENCE_IND", "N", "REVISION_COUNT", "4",
                "UPDATE_TIMESTAMP", ts),
            m("CUT_BLOCK_OPEN_ADMIN_ID", "2", "OPENING_PRIME_LICENCE_IND", newInd2, "REVISION_COUNT", "2",
                "UPDATE_TIMESTAMP", ts)),
        List.of(m("RESULTS_AUDIT_EVENT_ID", eventId, "RESULTS_AUDIT_ACTION_CODE", "UPD", "ACTION_DATE", ts)),
        List.of(m("RESULTS_AUDIT_DETAIL_ID", detailBase + "1", "RESULTS_AUDIT_EVENT_ID", eventId,
                "COLUMN_NAME", "OPENING_PRIME_LICENCE_IND", "NEW_VALUE", "N"),
            m("RESULTS_AUDIT_DETAIL_ID", detailBase + "2", "RESULTS_AUDIT_EVENT_ID", eventId,
                "COLUMN_NAME", "OPENING_PRIME_LICENCE_IND", "NEW_VALUE", newInd2)));
  }

  @Test
  void effectsNeutraliseGeneratedKeysReferencesAndRunTimestamps() {
    LocalDateTime now = LocalDateTime.of(2026, 11, 30, 10, 0, 5);
    Window w = new Window(now.minusSeconds(5), now.plusSeconds(1));
    Snapshot before = snap(START, List.of(), List.of());
    Map<String, Change> e = TableEffects.effects(TABLES, before, swapped("500", "90", now, "Y"), w);
    assertThat(e.get(CBOA.name()).updatedAfter()).hasSize(2);
    assertThat(e.get(EVENT.name()).inserted()).singleElement().satisfies(r -> {
      assertThat(r).containsEntry("RESULTS_AUDIT_EVENT_ID", "<RESULTS_AUDIT_EVENT#1>");
      assertThat(r).containsEntry("ACTION_DATE", "<now>");
    });
    assertThat(e.get(DETAIL.name()).inserted()).allSatisfy(r ->
        assertThat(r).containsEntry("RESULTS_AUDIT_EVENT_ID", "<RESULTS_AUDIT_EVENT#1>")
            .doesNotContainKey("UPDATE_TIMESTAMP"));
    assertThat(e.get(DETAIL.name()).describe()).isEqualTo("2 inserted, 0 updated, 0 deleted");
  }

  @Test
  void twoRunsWithTheSameEffectCompareEqualDespiteDifferentIdsAndTimes() {
    LocalDateTime t1 = LocalDateTime.of(2026, 11, 30, 10, 0, 5);
    LocalDateTime t2 = t1.plusSeconds(30);
    Window w1 = new Window(t1.minusSeconds(3), t1);
    Window w2 = new Window(t2.minusSeconds(3), t2);
    Snapshot before = snap(START, List.of(), List.of());
    Snapshot a1 = swapped("500", "90", t1, "Y");
    Snapshot a2 = swapped("777", "95", t2, "Y");
    List<Finding> f = TableEffects.compare("W", "o", TABLES, TableEffects.effects(TABLES, before, a1, w1),
        TableEffects.effects(TABLES, before, a2, w2), a1, a2, w1, w2);
    assertThat(f).isEmpty();
  }

  @Test
  void differentEffectsAreReported() {
    LocalDateTime t = LocalDateTime.of(2026, 11, 30, 10, 0, 5);
    Window w = new Window(t.minusSeconds(3), t);
    Snapshot before = snap(START, List.of(), List.of());
    Snapshot legacy = swapped("500", "90", t, "Y");
    Snapshot modern = swapped("501", "91", t, "N");
    List<Finding> f = TableEffects.compare("W", "o", TABLES, TableEffects.effects(TABLES, before, legacy, w),
        TableEffects.effects(TABLES, before, modern, w), legacy, modern, w, w);
    assertThat(f).extracting(Finding::location, Finding::kind).contains(
        org.assertj.core.groups.Tuple.tuple(
            "CUT_BLOCK_OPEN_ADMIN[CUT_BLOCK_OPEN_ADMIN_ID=2].OPENING_PRIME_LICENCE_IND", Kind.VALUE));
    assertThat(f).anySatisfy(x -> assertThat(x.location()).startsWith("RESULTS_AUDIT_DETAIL inserted"));

    Snapshot deleted = snap(List.of(START.get(0)), List.of(), List.of());
    List<Finding> d = TableEffects.compare("W", "o", TABLES, TableEffects.effects(TABLES, before, deleted, w),
        TableEffects.effects(TABLES, before, before, w), deleted, before, w, w);
    assertThat(d).extracting(Finding::legacy, Finding::modern).containsExactly(
        org.assertj.core.groups.Tuple.tuple("deleted", "kept"));
  }

  @Test
  void onlyRunDatesBecomePlaceholders() {
    Window w = new Window(LocalDateTime.of(2026, 11, 30, 10, 0), LocalDateTime.of(2026, 11, 30, 10, 1));
    assertThat(TableEffects.timeless("2026-11-30 10:00:30.0", w)).isEqualTo("<now>");
    assertThat(TableEffects.timeless("2026-11-30 00:00:00", w)).isEqualTo("<today>");
    assertThat(TableEffects.timeless("2026-11-29 10:00:30", w)).isEqualTo("2026-11-29 10:00:30");
    assertThat(TableEffects.timeless("APP", w)).isEqualTo("APP");
  }
}
