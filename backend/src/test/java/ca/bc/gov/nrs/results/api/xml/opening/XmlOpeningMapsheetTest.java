package ca.bc.gov.nrs.results.api.xml.opening;

import static ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningFixtures.definition;
import static ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningFixtures.rendered;
import static ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningFixtures.state;
import static ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningFixtures.work;
import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningState.OpeningTemp;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlGeometryValue;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningWork;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.InvalidDataAccessResourceUsageException;

/** handleMapsheetInfo + SET_MAPSHEET_INFO (§2.5, §9 C.9) with the R8 lock. */
class XmlOpeningMapsheetTest {

  private static final XmlGeometryValue GEOM = new XmlGeometryValue("POLYGON ((0 0, 1 0, 1 1, 0 0))", 1000003005);

  private XmlOpeningJdbc db;
  private XmlOpeningMapsheet mapsheet;
  private String tileSql;

  @BeforeEach
  void setUp() {
    db = new XmlOpeningJdbc();
    mapsheet = new XmlOpeningMapsheet(db.jdbc, "WHSE_BASEMAPPING.BCGS_20K_GRID", "GEOMETRY", "MAP_TILE");
    tileSql = String.format(XmlOpeningMapsheet.BCGS_TILE, "WHSE_BASEMAPPING.BCGS_20K_GRID", "MAP_TILE", "GEOMETRY");
  }

  private static OpeningTemp temp(String grid, String letter, String square, String number) {
    OpeningTemp t = new OpeningTemp();
    t.openingId = 5000L;
    t.adminDistrictNo = XmlOpeningFixtures.DISTRICT;
    t.actionCode = "I";
    t.mapsheetGrid = grid;
    t.mapsheetLetter = letter;
    t.mapsheetSquare = square;
    t.mapsheetQuad = "3";
    t.mapsheetSubQuad = "4";
    t.openingNumber = number;
    return t;
  }

  @Test
  void submittedMatchingMapsheetKeepsTheNumberAndResetsQuads() {
    OpeningTemp t = temp(" 92", "P", "39", "  12");
    mapsheet.setMapsheetInfo(t, "092", "P", "039");
    assertThat(t.mapsheetGrid).isEqualTo(" 92");
    assertThat(t.mapsheetSquare).isEqualTo("039");
    assertThat(t.mapsheetQuad).isEqualTo("0");
    assertThat(t.mapsheetSubQuad).isEqualTo("0");
    assertThat(t.openingNumber).isEqualTo("  12");
    assertThat(db.callsOf(XmlOpeningMapsheet.LOCK_MAPSHEET)).isEmpty();
  }

  @Test
  void submittedOtherMapsheetDropsTheNumber() {
    OpeningTemp t = temp(" 92", "O", "39", "  12");
    mapsheet.setMapsheetInfo(t, "092", "P", "039");
    assertThat(t.openingNumber).isNull();
    assertThat(t.mapsheetLetter).isEqualTo("P");
  }

  @Test
  void notSubmittedAndOptedInLocksTheMapsheetThenTakesMaxPlusOne() {
    db.scalars.put(XmlOpeningMapsheet.DISTRICT_OPTED_IN, List.of("Y"));
    db.objects.put(XmlOpeningMapsheet.NEXT_NUMBER, "13");
    OpeningTemp t = temp(null, null, null, null);
    mapsheet.setMapsheetInfo(t, "092", "P", "039");
    assertThat(t.openingNumber).isEqualTo("  13");
    assertThat(XmlOpeningMapsheet.LOCK_MAPSHEET).endsWith("FOR UPDATE");
    List<String> sqls = db.sqls();
    assertThat(sqls.indexOf(XmlOpeningMapsheet.LOCK_MAPSHEET)).isLessThan(sqls.indexOf(XmlOpeningMapsheet.NEXT_NUMBER));
    assertThat(db.callsOf(XmlOpeningMapsheet.LOCK_MAPSHEET).get(0).params())
        .containsEntry("grid", " 92").containsEntry("letter", "P").containsEntry("square", "039")
        .containsEntry("quad", "0").containsEntry("subQuad", "0");
  }

  @Test
  void overflowTakesTheFirstGapOrNull() {
    db.scalars.put(XmlOpeningMapsheet.DISTRICT_OPTED_IN, List.of("Y"));
    db.objects.put(XmlOpeningMapsheet.NEXT_NUMBER, "10000");
    db.objects.put(XmlOpeningMapsheet.FIRST_GAP, "5");
    OpeningTemp t = temp(null, null, null, null);
    mapsheet.setMapsheetInfo(t, "092", "P", "039");
    assertThat(t.openingNumber).isEqualTo("   5");
    db.objects.remove(XmlOpeningMapsheet.FIRST_GAP);
    OpeningTemp u = temp(null, null, null, null);
    mapsheet.setMapsheetInfo(u, "092", "P", "039");
    assertThat(u.openingNumber).isNull();
  }

  @Test
  void notOptedInOrMissingProfileLeavesNoNumber() {
    OpeningTemp t = temp(null, null, null, "  99");
    mapsheet.setMapsheetInfo(t, "092", "P", "039");
    assertThat(t.openingNumber).isNull();
    db.scalars.put(XmlOpeningMapsheet.DISTRICT_OPTED_IN, List.of("Y", "Y")); // TOO_MANY_ROWS -> 'N'
    OpeningTemp u = temp(null, null, null, null);
    mapsheet.setMapsheetInfo(u, "092", "P", "039");
    assertThat(u.openingNumber).isNull();
  }

  @Test
  void handleCallsSetMapsheetOnlyWhenTheTileDiffers() {
    db.scalars.put(tileSql, List.of("092P039"));
    XmlOpeningWork w = work("<rst:openingNumberKey><rst:mapsheetGrid>092</rst:mapsheetGrid>"
        + "<rst:mapsheetLetter>P</rst:mapsheetLetter><rst:mapsheetSquare>039</rst:mapsheetSquare>"
        + "<rst:mapsheetQuad>1</rst:mapsheetQuad><rst:mapsheetSubQuad>1</rst:mapsheetSubQuad>"
        + "<rst:openingNumber>5</rst:openingNumber></rst:openingNumberKey>"
        + definition("<rst:openingCategoryCode>FTML</rst:openingCategoryCode><rst:actionCode>I</rst:actionCode>"));
    XmlOpeningState s = state(w);
    s.geometry = GEOM;
    s.opening = temp(" 92", "P", "039", "   5");
    s.opening.mapsheetQuad = "1";
    assertThat(mapsheet.handle(w, s)).isTrue();
    assertThat(s.opening.mapsheetQuad).isEqualTo("1"); // unchanged: SET_MAPSHEET_INFO not called
    assertThat(db.callsOf(tileSql).get(0).params()).containsEntry("srid", 1000003005);

    db.scalars.put(tileSql, List.of("092P040"));
    assertThat(mapsheet.handle(w, s)).isTrue();
    assertThat(s.opening.mapsheetSquare).isEqualTo("040");
    assertThat(s.opening.openingNumber).isNull();
  }

  @Test
  void handleSkipsUpdatesAndOpeningsWithoutGeometry() {
    XmlOpeningWork w = work(definition("<rst:actionCode>U</rst:actionCode>"));
    XmlOpeningState s = state(w);
    s.geometry = GEOM;
    s.opening = temp(null, null, null, null);
    s.opening.actionCode = "U";
    assertThat(mapsheet.handle(w, s)).isTrue();
    s.opening.actionCode = "O";
    s.geometry = null;
    assertThat(mapsheet.handle(w, s)).isTrue();
    assertThat(db.calls).isEmpty();
  }

  @Test
  void aLookupFailureIsTheJavaMessage() {
    db.failures.put(tileSql, new InvalidDataAccessResourceUsageException("ORA-00942: table or view does not exist"));
    XmlOpeningWork w = work(definition("<rst:actionCode>I</rst:actionCode>"));
    XmlOpeningState s = state(w);
    s.geometry = GEOM;
    s.opening = temp(null, null, null, null);
    assertThat(mapsheet.handle(w, s)).isFalse();
    assertThat(rendered(w).get(0)).startsWith("handleMapsheetInfo failed: ")
        .contains("ORA-00942");
  }

  @Test
  void emptyGridTableDisablesTheLookup() {
    XmlOpeningMapsheet off = new XmlOpeningMapsheet(db.jdbc, "", "GEOMETRY", "MAP_TILE");
    XmlOpeningWork w = work(definition("<rst:actionCode>I</rst:actionCode>"));
    XmlOpeningState s = state(w);
    s.geometry = GEOM;
    s.opening = temp(null, null, null, null);
    assertThat(off.handle(w, s)).isTrue();
    assertThat(db.calls).isEmpty();
  }

  @Test
  void normalisation() {
    assertThat(XmlOpeningMapsheet.gridNorm("083")).isEqualTo(" 83");
    assertThat(XmlOpeningMapsheet.gridNorm("103")).isEqualTo("103");
    assertThat(XmlOpeningMapsheet.squareNorm("12")).isEqualTo("012");
  }
}
