package ca.bc.gov.nrs.results.api.geometry;

import static ca.bc.gov.nrs.results.api.geometry.GeoJdbc.row;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.audit.AuditContext;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.Map;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * RESULTS_OG / ATUG / SSG_AR_IUD_TRG (V11.00192 / 00186 / 00213) with RESULTS_AUDIT.INSERT_AUDIT_GEOM_DETAIL:
 * the EN gate, the 'Spatial' detail per branch, the business identifiers, the UPDATING compare and the
 * server-side snapshot into RESULTS_AUDIT_GEOMETRY.
 */
class GeoAuditTest {

  private static final AuditContext EVENT = new AuditContext(900L, 42L, null, null, null, null, "IDIR\\JSMITH");

  private GeoJdbc db;
  private AuditService audit;
  private GeoAudit geo;

  @BeforeEach
  void setUp() {
    db = new GeoJdbc();
    audit = mock(AuditService.class);
    geo = new GeoAudit(db.jdbc, audit);
    db.scalars.put(GeoAudit.NEXT_DETAIL_ID, List.of(5001L));
  }

  @Test
  void withNoActiveEventNothingIsWritten() {
    geo.inserted(GeoTable.OPENING_GEOMETRY, 42L);
    geo.beforeDelete(GeoTable.STOCKING_STANDARD_GEOMETRY, 7L);
    geo.updated(GeoTable.OPENING_GEOMETRY, 42L, row(), row("FEATURE_AREA", 1), true);
    assertThat(geo.active()).isFalse();
    assertThat(db.calls).isEmpty();
  }

  @Test
  void anyActiveEventOpensTheGateWhateverTheOpeningStatus() {
    // EN gate: no opening-status filter (a NULL / DFT status still audits geometry).
    when(audit.current()).thenReturn(EVENT);
    geo.inserted(GeoTable.OPENING_GEOMETRY, 42L);
    assertThat(db.dml()).hasSize(2);
  }

  @Test
  void insertWritesANewSpatialDetailThenTheSnapshotOfTheNewRow() {
    when(audit.current()).thenReturn(EVENT);
    geo.inserted(GeoTable.OPENING_GEOMETRY, 42L);

    assertThat(db.dml()).containsExactly(GeoAudit.INSERT_DETAIL,
        String.format(GeoAudit.SNAPSHOT, "the.opening_geometry", "opening_id"));
    assertThat(db.last(GeoAudit.INSERT_DETAIL).params()).containsEntry("detail", 5001L)
        .containsEntry("event", 900L).containsEntry("tbl", "OPENING_GEOMETRY").containsEntry("bid", "Opening Id: 42")
        .containsEntry("old", null).containsEntry("new", "Spatial").containsEntry("userId", "IDIR\\JSMITH");
    assertThat(db.calls.get(db.calls.size() - 1).params()).containsEntry("detail", 5001L).containsEntry("key", 42L);
  }

  @Test
  void theSnapshotCopiesTheRowServerSideWithUpdateUserAndTimeAsEntryValues() {
    assertThat(GeoAudit.SNAPSHOT).contains("SELECT :detail, g.geometry,")
        .contains("g.update_userid, g.update_timestamp, g.update_userid, g.update_timestamp, g.revision_count FROM");
    assertThat(GeoAudit.INSERT_DETAIL).contains("'GEOMETRY'").contains("SYSDATE");
  }

  @Test
  void deleteWritesAnOldSpatialDetailBeforeTheRowGoes() {
    when(audit.current()).thenReturn(EVENT);
    geo.beforeDelete(GeoTable.ACTIVITY_TREATMENT_GEOMETRY, 9L);
    assertThat(db.last(GeoAudit.INSERT_DETAIL).params()).containsEntry("bid", "ATU Id: 9")
        .containsEntry("old", "Spatial").containsEntry("new", null)
        .containsEntry("tbl", "ACTIVITY_TREATMENT_GEOMETRY");
    assertThat(db.dml().get(1)).isEqualTo(String.format(GeoAudit.SNAPSHOT, "the.activity_treatment_geometry",
        "activity_treatment_unit_id"));
  }

  @Test
  void anSuGeometryDeleteKeepsTheTriggersIdentifierWithoutTheId() {
    // RESULTS_SSG_AR_IUD_TRG used :NEW.stocking_standard_unit_id when deleting (NULL): 'SU Id: '.
    when(audit.current()).thenReturn(EVENT);
    geo.beforeDelete(GeoTable.STOCKING_STANDARD_GEOMETRY, 7L);
    assertThat(db.last(GeoAudit.INSERT_DETAIL).params()).containsEntry("bid", "SU Id: ");
    geo.inserted(GeoTable.STOCKING_STANDARD_GEOMETRY, 7L);
    assertThat(db.last(GeoAudit.INSERT_DETAIL).params()).containsEntry("bid", "SU Id: 7");
  }

  @Test
  void anUpdateIsAuditedOnlyWhenACompareColumnOrTheGeometryChanged() {
    when(audit.current()).thenReturn(EVENT);
    Map<String, Object> before = row("OPENING_ID", 42L, "FEATURE_AREA", new BigDecimal("1.5000"),
        "FEATURE_PERIMETER", null, "FEATURE_CLASS_SKEY", 2409L, "DATA_QUALITY_COMMENT", "x");
    Map<String, Object> same = row("OPENING_ID", new BigDecimal(42), "FEATURE_AREA", new BigDecimal("1.5"),
        "FEATURE_PERIMETER", 0, "FEATURE_CLASS_SKEY", 2409, "DATA_QUALITY_COMMENT", "x");
    geo.updated(GeoTable.OPENING_GEOMETRY, 42L, before, same, false);
    assertThat(db.dml()).isEmpty();

    geo.updated(GeoTable.OPENING_GEOMETRY, 42L, before, same, true);
    assertThat(db.last(GeoAudit.INSERT_DETAIL).params()).containsEntry("old", "Spatial")
        .containsEntry("new", "Spatial").containsEntry("bid", "Opening Id: 42");
  }

  @Test
  void theUpdateCompareUsesTheTriggersNvlSentinels() {
    GeoTable t = GeoTable.STOCKING_STANDARD_GEOMETRY;
    assertThat(GeoAudit.attributesChanged(t, row("FEATURE_AREA", 0), row())).isFalse();
    assertThat(GeoAudit.attributesChanged(t, row("FEATURE_AREA", 1), row())).isTrue();
    assertThat(GeoAudit.attributesChanged(t, row("CAPTURE_METHOD_CODE", "~"), row())).isFalse();
    assertThat(GeoAudit.attributesChanged(t, row("DATA_SOURCE_CODE", "A"), row("DATA_SOURCE_CODE", "B"))).isTrue();
    assertThat(GeoAudit.attributesChanged(t, row("DATA_QUALITY_COMMENT", "a"), row())).isTrue();
    assertThat(GeoAudit.attributesChanged(t, row("STOCKING_STANDARD_UNIT_ID", 7L),
        row("STOCKING_STANDARD_UNIT_ID", 8L))).isTrue();
    assertThat(GeoAudit.attributesChanged(t, row("OBSERVATION_DATE", Timestamp.valueOf("2020-01-01 10:00:00")),
        row("OBSERVATION_DATE", Timestamp.valueOf("2020-01-01 10:00:01")))).isTrue();
    assertThat(GeoAudit.attributesChanged(t, row("OBSERVATION_DATE", Timestamp.valueOf("8765-04-03 00:00:00")),
        row())).isFalse();
    // update_userid / revision_count are not compared.
    assertThat(GeoAudit.attributesChanged(t, row("REVISION_COUNT", 1), row("REVISION_COUNT", 2))).isFalse();
  }

  @Test
  void aSnapshotThatFindsNoRowFailsTheSave() {
    when(audit.current()).thenReturn(EVENT);
    db.updates.put(String.format(GeoAudit.SNAPSHOT, "the.opening_geometry", "opening_id"), 0);
    assertThatThrownBy(() -> geo.inserted(GeoTable.OPENING_GEOMETRY, 42L)).isInstanceOf(IllegalStateException.class);
  }

  @Test
  void attributesReadTheCompareColumnsWithoutTheGeometry() {
    geo.attributes(GeoTable.ACTIVITY_TREATMENT_GEOMETRY, 9L);
    String sql = db.calls.get(0).sql();
    assertThat(sql).startsWith("SELECT activity_treatment_unit_id, feature_area").doesNotContain("geometry,")
        .endsWith("FROM the.activity_treatment_geometry WHERE activity_treatment_unit_id = :key");
  }
}
