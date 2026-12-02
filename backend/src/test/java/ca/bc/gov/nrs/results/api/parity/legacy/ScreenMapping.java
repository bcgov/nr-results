package ca.bc.gov.nrs.results.api.parity.legacy;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * How a legacy result lines up with a new one. Names match automatically ({@link ParityNames#key}); the
 * mapping adds what doesn't: aliases, ignored fields, and which cursor is which list.
 *
 * <pre>
 * ScreenMapping.screen()
 *     .alias("P_O_OPENING_NUMBER_1", "openingNumber1")
 *     .ignoreModern("editEnabled")
 *     .list("P_RESULTS", "rows", "activityTreatmentUnitId")
 *     .column("P_RESULTS", "PROJECT_ID", "projectId")
 * </pre>
 */
public final class ScreenMapping {

  /** Inputs echoed back by every screen MAINLINE (search criteria and user context): never compared. */
  public static final List<String> INPUT_ECHO = List.of(
      "P_ACTION", "P_NEW_.*", "P_USER_.*", "P_USERID", "P_ERROR_MESSAGE", "P_SORT_.*");

  /**
   * The tombstone header every opening screen MAINLINE returns. The TOMBSTONE screen compares it once; the
   * other screens ignore it ({@link #screen()}).
   */
  public static final List<String> TOMBSTONE_OUTS = List.of(
      "P_ORG_UNIT_NO", "P_OPENING_STATUS_CODE", "P_OPENING_STATUS_DESC", "P_CLIENT_NUMBER", "P_CLIENT_LOCN_CODE",
      "P_CLIENT_NAME", "P_OPENING_NUMBER_[1-4]", "P_OPENING_ID", "P_LICENSEE_OPENING_ID", "P_FOREST_FILE_ID",
      "P_CUTTING_PERMIT_ID", "P_TIMBER_MARK", "P_CUT_BLOCK_ID", "P_EXHIBIT_A_AREA", "P_DISTURBANCE_GROSS_AREA",
      "P_NAR_AREA", "P_FOREST_COVER_AREA");

  /** One cursor ↔ list pairing. */
  public record ListMap(String cursor, String listPath, List<String> keyFields, Map<String, String> columns,
      Set<String> ignoredColumns, Set<String> ignoredFields, boolean ordered) {}

  private final Map<String, String> aliases = new LinkedHashMap<>();
  private final List<Pattern> ignoredLegacy = new ArrayList<>();
  private final List<Pattern> ignoredModern = new ArrayList<>();
  private final Map<String, ListMap> lists = new LinkedHashMap<>();
  private boolean compareErrors = true;

  private ScreenMapping() {}

  /** A screen mapping: input echoes and the tombstone header ignored. */
  public static ScreenMapping screen() {
    ScreenMapping m = new ScreenMapping();
    INPUT_ECHO.forEach(m::ignoreLegacy);
    TOMBSTONE_OUTS.forEach(m::ignoreLegacy);
    return m;
  }

  /** A mapping that compares everything except the input echoes (used by TOMBSTONE). */
  public static ScreenMapping all() {
    ScreenMapping m = new ScreenMapping();
    INPUT_ECHO.forEach(m::ignoreLegacy);
    return m;
  }

  /** Legacy OUT parameter (or STRUCT attribute) {@code legacy} is the new field at {@code modernPath}. */
  public ScreenMapping alias(String legacy, String modernPath) {
    aliases.put(legacy.toUpperCase(Locale.ROOT), modernPath);
    return this;
  }

  /** Legacy OUT parameters (regex, case-insensitive) that have no counterpart and are not compared. */
  public ScreenMapping ignoreLegacy(String... regex) {
    for (String r : regex) ignoredLegacy.add(Pattern.compile(r, Pattern.CASE_INSENSITIVE));
    return this;
  }

  /** New scalar fields (regex on the dotted path) that have no legacy counterpart. */
  public ScreenMapping ignoreModern(String... regex) {
    for (String r : regex) ignoredModern.add(Pattern.compile(r));
    return this;
  }

  /**
   * Cursor {@code cursor} is the new list at {@code listPath} ("" for a service returning a bare list).
   * Rows are matched by {@code keyFields} (new field names); with none, by whole-row content.
   */
  public ScreenMapping list(String cursor, String listPath, String... keyFields) {
    lists.put(cursor.toUpperCase(Locale.ROOT), new ListMap(cursor.toUpperCase(Locale.ROOT), listPath,
        List.of(keyFields), new LinkedHashMap<>(), new LinkedHashSet<>(), new LinkedHashSet<>(), true));
    return this;
  }

  /** Like {@link #list} for a cursor whose order is not meaningful (no ORDER finding is raised). */
  public ScreenMapping unorderedList(String cursor, String listPath, String... keyFields) {
    lists.put(cursor.toUpperCase(Locale.ROOT), new ListMap(cursor.toUpperCase(Locale.ROOT), listPath,
        List.of(keyFields), new LinkedHashMap<>(), new LinkedHashSet<>(), new LinkedHashSet<>(), false));
    return this;
  }

  /** Cursor column {@code column} is new field {@code field} of the list's rows. */
  public ScreenMapping column(String cursor, String column, String field) {
    listMap(cursor).columns().put(column.toUpperCase(Locale.ROOT), field);
    return this;
  }

  /** Cursor columns with no counterpart. */
  public ScreenMapping ignoreColumns(String cursor, String... columns) {
    for (String c : columns) listMap(cursor).ignoredColumns().add(c.toUpperCase(Locale.ROOT));
    return this;
  }

  /** Row fields of the new list with no counterpart (regex on the field name). */
  public ScreenMapping ignoreFields(String cursor, String... fields) {
    for (String f : fields) listMap(cursor).ignoredFields().add(f);
    return this;
  }

  /** Don't compare error outcomes (for comparisons fed by another screen's call). */
  public ScreenMapping skipErrors() {
    compareErrors = false;
    return this;
  }

  private ListMap listMap(String cursor) {
    ListMap l = lists.get(cursor.toUpperCase(Locale.ROOT));
    if (l == null) throw new IllegalArgumentException("map the cursor first: " + cursor);
    return l;
  }

  public Map<String, String> aliases() {
    return aliases;
  }

  public Map<String, ListMap> lists() {
    return lists;
  }

  public boolean compareErrors() {
    return compareErrors;
  }

  public boolean legacyIgnored(String name) {
    if (aliases.containsKey(name.toUpperCase(Locale.ROOT))) return false;
    return ignoredLegacy.stream().anyMatch(p -> p.matcher(name).matches());
  }

  public boolean modernIgnored(String path) {
    if (aliases.containsValue(path)) return false;
    return ignoredModern.stream().anyMatch(p -> p.matcher(path).matches());
  }
}
