package ca.bc.gov.nrs.results.api.xml.opening;

import static ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningResolver.lpad;

import ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningState.OpeningTemp;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlGeometryValue;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningWork;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The mapsheet and opening number of a new opening (docs/legacy/esf-submissions.md §2.5 "Mapsheet / opening number",
 * §9 C.9):
 * <ul>
 *   <li>{@code OpeningProcessor.handleMapsheetInfo} + {@code calc/MapsheetCalculator} (Java agent, insert and
 *       amalgamation with an opening geometry only): the BCGS 20K tile that intersects the geometry the most, parsed
 *       as grid (chars 1-3), letter (4), square (5-7). When no key was submitted, or the submitted grid / letter /
 *       square differ (plain string compare), {@code SET_MAPSHEET_INFO} is called. Any failure is the processing
 *       error {@code "handleMapsheetInfo failed: <exception>"} and stops the opening.</li>
 *   <li>{@code RESULTS_PROCESS_XML.SET_MAPSHEET_INFO} (PX:4408-4589): rewrites the accumulated mapsheet and opening
 *       number. Register R8: the MAX+1 per mapsheet (first gap after 9999) is kept, and the mapsheet's existing
 *       opening rows are locked ({@code SELECT ... FOR UPDATE}) before the MAX is read so two submissions in flight
 *       cannot both take it while the first is uncommitted. The first opening ever generated on an empty mapsheet has
 *       no row to lock (documented gap, docs/xml-submission-opening.md).</li>
 * </ul>
 * The legacy agent read the grid from the BC Geographic Warehouse over a separate connection; here the grid table is
 * read through the application datasource ({@code results.xml.bcgs-grid-table}, legacy preference
 * {@code whse-table-bcgs-grid}); the geometry stays in the database (the intersection area is computed in SQL).
 */
@Component
class XmlOpeningMapsheet {

  private static final Pattern TABLE = Pattern.compile("[A-Za-z0-9_$#]+(\\.[A-Za-z0-9_$#]+)?");

  static final String DISTRICT_OPTED_IN = "SELECT NVL(gen_opening_number_ind, 'N') FROM the.results_district_profile"
      + " WHERE org_unit_no = :district";
  /** R8: lock the mapsheet's openings before taking MAX+1. */
  static final String LOCK_MAPSHEET = "SELECT opening_id FROM the.opening WHERE mapsheet_grid = :grid"
      + " AND mapsheet_letter = :letter AND mapsheet_square = :square AND mapsheet_quad = :quad"
      + " AND mapsheet_sub_quad = :subQuad FOR UPDATE";
  /**
   * {@code c_get_next_opening_number} (PX:4437-4469): MAX numeric number + 1, or 1. {@code results_isnumeric} is
   * an implicit TO_NUMBER that succeeds ({@code VALIDATE_CONVERSION}). The legacy UNION ALL with the opening temp
   * table only ever saw this opening's own row, whose mapsheet is the one being replaced, so it never matched.
   */
  static final String NEXT_NUMBER = "SELECT TO_CHAR(NVL(MAX(TO_NUMBER(TRIM(opening_number))) + 1, 1))"
      + " FROM the.opening WHERE VALIDATE_CONVERSION(opening_number AS NUMBER) = 1 AND mapsheet_grid = :grid"
      + " AND mapsheet_letter = :letter AND mapsheet_square = :square AND mapsheet_quad = :quad"
      + " AND mapsheet_sub_quad = :subQuad";
  /** {@code c_get_gap} (PX:4471-4493): the first gap from 1 (OPENING only), or NULL. */
  static final String FIRST_GAP = "SELECT TO_CHAR(MIN(generated_opening_number)) FROM (SELECT"
      + " TO_NUMBER(TRIM(opening_number)) opening_number, ROW_NUMBER() OVER (ORDER BY TO_NUMBER(TRIM(opening_number)))"
      + " generated_opening_number FROM the.opening WHERE mapsheet_grid = :grid AND mapsheet_letter = :letter"
      + " AND mapsheet_square = :square AND mapsheet_quad = :quad AND mapsheet_sub_quad = :subQuad"
      + " AND RPAD(TRIM(opening_number), 4, '0') != '0000' AND VALIDATE_CONVERSION(opening_number AS NUMBER) = 1)"
      + " WHERE opening_number != generated_opening_number";
  /**
   * {@code MapsheetCalculator.getBCGSMapReference}: tiles with {@code SDO_ANYINTERACT}, the largest intersection area
   * first (Java kept the first tile with a strictly larger JTS area; a zero-area touch never wins).
   */
  static final String BCGS_TILE = "SELECT map_tile FROM (SELECT g.%2$s map_tile,"
      + " SDO_GEOM.SDO_AREA(SDO_GEOM.SDO_INTERSECTION(g.%3$s, s.geom, 0.0005), 0.0005) a"
      + " FROM %1$s g, (SELECT " + XmlGeometryValue.sql("wkt", "srid") + " geom FROM dual) s"
      + " WHERE SDO_ANYINTERACT(g.%3$s, s.geom) = 'TRUE') WHERE a > 0 ORDER BY a DESC, map_tile"
      + " FETCH FIRST 1 ROWS ONLY";

  private final NamedParameterJdbcTemplate jdbc;
  private final String gridTable;
  private final String geometryColumn;
  private final String mapTileColumn;

  XmlOpeningMapsheet(NamedParameterJdbcTemplate jdbc,
      @Value("${results.xml.bcgs-grid-table:WHSE_BASEMAPPING.BCGS_20K_GRID}") String gridTable,
      @Value("${results.xml.bcgs-grid-geometry-column:GEOMETRY}") String geometryColumn,
      @Value("${results.xml.bcgs-grid-map-tile-column:MAP_TILE}") String mapTileColumn) {
    this.jdbc = jdbc;
    this.gridTable = gridTable == null ? "" : gridTable.trim();
    this.geometryColumn = ident(geometryColumn);
    this.mapTileColumn = ident(mapTileColumn);
  }

  /**
   * {@code handleMapsheetInfo} for an accumulated insert / amalgamation. Returns false (message added) on failure.
   * An empty {@code results.xml.bcgs-grid-table} disables the lookup (no tile: nothing changes, as when Java found
   * none).
   */
  boolean handle(XmlOpeningWork w, XmlOpeningState s) {
    OpeningTemp t = s.opening;
    if (t == null || !("I".equals(t.actionCode) || "O".equals(t.actionCode))) return true;
    try {
      if (s.geometry == null) return true;
      String code = gridTable.isEmpty() ? null : tile(s.geometry);
      if (code == null) return true;
      String grid = code.substring(0, 3);
      String letter = code.substring(3, 4);
      String square = code.substring(4, 7);
      XmlOpeningInput.NumberKey nk = s.input.keys().openingNumberKey();
      if (nk == null || !grid.equals(nk.grid()) || !letter.equals(nk.letter()) || !square.equals(nk.square())) {
        setMapsheetInfo(t, grid, letter, square);
      }
      return true;
    } catch (RuntimeException e) {
      if (XmlOpeningFailures.recoverable(e)) throw e;
      w.add(XmlOpeningMessages.proText("handleMapsheetInfo failed: " + e));
      return false;
    }
  }

  /** {@code MapsheetCalculator.getOpeningNumber}: the map tile code (e.g. {@code 092P039}), or null. */
  String tile(XmlGeometryValue g) {
    if (!TABLE.matcher(gridTable).matches()) throw new IllegalStateException("Bad BCGS grid table: " + gridTable);
    List<String> v = jdbc.queryForList(String.format(BCGS_TILE, gridTable, mapTileColumn, geometryColumn),
        new MapSqlParameterSource("wkt", g.wkt()).addValue("srid", g.srid()), String.class);
    return v.isEmpty() ? null : v.get(0);
  }

  /** {@code SET_MAPSHEET_INFO(p_opening_id, p_grid, p_letter, p_square)} on the accumulated opening. */
  void setMapsheetInfo(OpeningTemp t, String pGrid, String pLetter, String pSquare) {
    String subNumber = t.openingNumber == null ? null : lpad(t.openingNumber, 4, ' ');
    String subGrid = gridNorm(t.mapsheetGrid);
    String subSquare = squareNorm(t.mapsheetSquare);
    String grid = gridNorm(pGrid);
    String square = squareNorm(pSquare);
    String quad = "0";
    String subQuad = "0";

    List<String> opted = jdbc.queryForList(DISTRICT_OPTED_IN, new MapSqlParameterSource("district", t.adminDistrictNo),
        String.class);
    String optedIn = opted.size() == 1 ? opted.get(0) : "N";

    boolean submitted = t.mapsheetGrid != null && !t.mapsheetGrid.isBlank();
    boolean matches = subGrid != null && subGrid.equals(grid) && Objects.equals(t.mapsheetLetter, pLetter)
        && t.mapsheetLetter != null && subSquare != null && subSquare.equals(square);

    String number;
    if (submitted) {
      // TODO in legacy: no duplicate check of a submitted number (kept).
      number = matches ? subNumber : null;
    } else if ("Y".equals(optedIn)) {
      // The cursor filtered on p_mapsheet_square raw (not normalised): kept.
      MapSqlParameterSource p = new MapSqlParameterSource("grid", grid).addValue("letter", pLetter)
          .addValue("square", pSquare).addValue("quad", quad).addValue("subQuad", subQuad);
      jdbc.queryForList(LOCK_MAPSHEET, p, Long.class);
      number = jdbc.queryForObject(NEXT_NUMBER, p, String.class);
      if (number != null) {
        if (Long.parseLong(number) > 9999) number = jdbc.queryForObject(FIRST_GAP, p, String.class);
        if (number != null) number = lpad(number, 4, ' ');
      } else {
        number = "1";
      }
    } else {
      number = null;
    }

    t.mapsheetGrid = grid;
    t.mapsheetLetter = pLetter == null ? null : emptyToNull(pLetter.trim());
    t.mapsheetSquare = square == null ? null : emptyToNull(square.trim());
    t.mapsheetQuad = quad;
    t.mapsheetSubQuad = subQuad;
    t.openingNumber = number;
  }

  /** {@code LPAD(LTRIM(TRIM(grid),'0'),3)}: '083' becomes ' 83'. */
  static String gridNorm(String grid) {
    if (grid == null) return null;
    String g = XmlOpeningResolver.stripLeadingZeros(grid.trim());
    return g == null ? null : lpad(g, 3, ' ');
  }

  /** {@code LPAD(TRIM(square),3,'0')}: '12' becomes '012'. */
  static String squareNorm(String square) {
    if (square == null) return null;
    String q = square.trim();
    return q.isEmpty() ? null : lpad(q, 3, '0');
  }

  private static String emptyToNull(String s) {
    return s.isEmpty() ? null : s;
  }

  private static String ident(String s) {
    if (s == null || !s.matches("[A-Za-z0-9_$#]+")) throw new IllegalArgumentException("Bad column name: " + s);
    return s;
  }
}
