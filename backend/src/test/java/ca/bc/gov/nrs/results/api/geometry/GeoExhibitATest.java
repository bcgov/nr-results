package ca.bc.gov.nrs.results.api.geometry;

import static ca.bc.gov.nrs.results.api.geometry.GeoJdbc.row;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.audit.AuditContext;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.geometry.GeoExhibitA.Target;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** RESULTS_WOODLOT_EXHIBIT_A (V9.00902): the four variants, their add / change SQL and the geometry audit. */
class GeoExhibitATest {

  private static final AuditContext EVENT = new AuditContext(900L, 42L, null, null, "APP", null, "IDIR\\JSMITH");

  private GeoJdbc db;
  private AuditService audit;
  private GeoExhibitA exhibitA;

  @BeforeEach
  void setUp() {
    db = new GeoJdbc();
    audit = mock(AuditService.class);
    exhibitA = new GeoExhibitA(db.jdbc, new GeoAudit(db.jdbc, audit));
    db.objects.put(GeoExhibitA.COUNT_SOURCE, 1);
    db.scalars.put(GeoAudit.NEXT_DETAIL_ID, List.of(5001L));
  }

  @Test
  void noExhibitAPolygonIsNoGeometryAndSeveralIsTooMany() {
    db.objects.put(GeoExhibitA.COUNT_SOURCE, 0);
    assertThatThrownBy(() -> exhibitA.createOpeningGeometry(42L, "U"))
        .isInstanceOf(BusinessRuleException.class).hasMessage(GeoExhibitA.NO_GEOMETRY);
    db.objects.put(GeoExhibitA.COUNT_SOURCE, 2);
    assertThatThrownBy(() -> exhibitA.createSsuGeometry(42L, 7L, "U")).hasMessage(GeoExhibitA.TOO_MANY);
    assertThat(db.dml()).isEmpty();
  }

  @Test
  void theSourceIsThePrimeBlocksNonNullCutBlockGeometry() {
    assertThat(GeoExhibitA.SOURCE).isEqualTo(" FROM the.cut_block_geom cbg, the.cut_block_open_admin cboa"
        + " WHERE cbg.cb_skey = cboa.cb_skey AND cboa.opening_prime_licence_ind = 'Y'"
        + " AND cboa.opening_id = :opening AND cbg.geometry IS NOT NULL");
  }

  @Test
  void openingAddInsertsEveryColumnWithTheExhibitAComment() {
    exhibitA.createOpeningGeometry(42L, "IDIR\\JSMITH");
    assertThat(db.dml()).containsExactly(Target.OPENING.insert());
    assertThat(Target.OPENING.insert()).contains("SELECT :key, cbg.geometry, ROUND(SDO_GEOM.SDO_AREA(cbg.geometry,"
        + " 0.0005) / 10000, 4), ROUND(SDO_GEOM.SDO_LENGTH(cbg.geometry, 0.0005), 4), NULL, NULL, :skey, NULL,"
        + " 'Created from Exhibit A', :user, SYSDATE, :user, SYSDATE, 1 FROM the.cut_block_geom");
    assertThat(db.last(Target.OPENING.insert()).params()).containsEntry("key", 42L).containsEntry("skey", 2409L)
        .containsEntry("user", "IDIR\\JSMITH");
  }

  @Test
  void openingAddUnderAnEventIsAuditedAfterTheInsert() {
    when(audit.current()).thenReturn(EVENT);
    exhibitA.createOpeningGeometry(42L, "IDIR\\JSMITH");
    assertThat(db.dml()).containsExactly(Target.OPENING.insert(), GeoAudit.INSERT_DETAIL,
        String.format(GeoAudit.SNAPSHOT, "the.opening_geometry", "opening_id"));
    assertThat(db.last(GeoAudit.INSERT_DETAIL).params()).containsEntry("new", "Spatial")
        .containsEntry("bid", "Opening Id: 42");
  }

  @Test
  void openingChangeUpdatesTheSetColumnsAtTheRevisionReadAndAuditsAChangedGeometry() {
    when(audit.current()).thenReturn(EVENT);
    db.scalars.put(Target.OPENING.init(), List.of(3L));
    String attrs = String.format(GeoAudit.ATTRIBUTES, "the.opening_geometry", "opening_id");
    db.rows.put(attrs, new ArrayList<>(List.of(List.of(row("OPENING_ID", 42L, "FEATURE_AREA", 1)),
        List.of(row("OPENING_ID", 42L, "FEATURE_AREA", 1)))));
    String relate = String.format(GeoExhibitA.GEOMETRY_CHANGES, "the.opening_geometry", "opening_id");
    db.objects.put(relate, "Y");

    exhibitA.createOpeningGeometry(42L, "IDIR\\JSMITH");

    assertThat(db.dml()).containsExactly(Target.OPENING.update(), GeoAudit.INSERT_DETAIL,
        String.format(GeoAudit.SNAPSHOT, "the.opening_geometry", "opening_id"));
    assertThat(Target.OPENING.update()).contains("capture_method_code = NULL, data_source_code = NULL,"
        + " observation_date = NULL, data_quality_comment = 'Created from Exhibit A',")
        .endsWith("revision_count = revision_count + 1 WHERE g.opening_id = :key AND g.revision_count = :rc");
    assertThat(db.last(Target.OPENING.update()).params()).containsEntry("rc", 3L);
    assertThat(db.last(GeoAudit.INSERT_DETAIL).params()).containsEntry("old", "Spatial")
        .containsEntry("new", "Spatial");
    assertThat(relate).contains("SDO_GEOM.RELATE(g.geometry, 'EQUAL', cbg.geometry, 0.0005) = 'FALSE'");
  }

  @Test
  void aChangeThatRewritesTheSamePolygonAndValuesIsNotAudited() {
    when(audit.current()).thenReturn(EVENT);
    db.scalars.put(Target.SSU.init(), List.of(3L));
    db.objects.put(String.format(GeoExhibitA.GEOMETRY_CHANGES, "the.stocking_standard_geometry",
        "stocking_standard_unit_id"), "N");
    exhibitA.createSsuGeometry(42L, 7L, "U");
    assertThat(db.dml()).containsExactly(Target.SSU.update());
  }

  @Test
  void aStaleGeometryRevisionIsRecordModified() {
    db.scalars.put(Target.SSU.init(), List.of(3L));
    db.updates.put(Target.SSU.update(), 0);
    assertThatThrownBy(() -> exhibitA.createSsuGeometry(42L, 7L, "U"))
        .hasMessage("results.web.usr.database.record.modified2");
  }

  @Test
  void suVariantsSetOnlyGeometryAreaPerimeterAndFeatureClass() {
    assertThat(Target.SSU.update()).doesNotContain("data_quality_comment").doesNotContain("capture_method_code")
        .contains("feature_class_skey = :skey");
    assertThat(Target.SSU.insert()).contains("NULL, NULL, :skey, NULL, NULL, :user");
    exhibitA.createSsuGeometry(42L, 7L, "U");
    assertThat(db.last(Target.SSU.insert()).params()).containsEntry("skey", 2408L).containsEntry("key", 7L);
    exhibitA.createSsuAmendGeometry(42L, 7L, "U");
    assertThat(db.last(Target.SSU_AMEND.insert()).params()).containsEntry("skey", 2408L);
    assertThat(Target.SSU_AMEND.insert()).startsWith("INSERT INTO the.stocking_standard_amd_geometry");
  }

  @Test
  void amendmentAndForestCoverGeometryHaveNoAuditTrigger() {
    when(audit.current()).thenReturn(EVENT);
    exhibitA.createSsuAmendGeometry(42L, 7L, "U");
    exhibitA.createForestCoverGeometry(42L, 11L, "U");
    assertThat(db.dml()).containsExactly(Target.SSU_AMEND.insert(), Target.FOREST_COVER.insert());
    assertThat(db.last(Target.FOREST_COVER.insert()).params()).containsEntry("skey", 2067L)
        .containsEntry("key", 11L);
  }

  @Test
  void forestCoverDecidesAddOrChangeByRowExistence() {
    // Legacy never called INIT here (stale package state decided add vs change): fixed.
    db.scalars.put(Target.FOREST_COVER.init(), List.of(4L));
    exhibitA.createForestCoverGeometry(42L, 11L, "U");
    assertThat(db.dml()).containsExactly(Target.FOREST_COVER.update());
    assertThat(Target.FOREST_COVER.init())
        .isEqualTo("SELECT revision_count FROM the.forest_cover_geometry WHERE forest_cover_id = :key FOR UPDATE");
    assertThat(db.last(Target.FOREST_COVER.update()).params()).containsEntry("rc", 4L);
  }
}
