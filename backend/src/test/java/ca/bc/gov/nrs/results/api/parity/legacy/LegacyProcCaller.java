package ca.bc.gov.nrs.results.api.parity.legacy;

import ca.bc.gov.nrs.results.api.parity.legacy.ProcSignature.Param;
import java.math.BigDecimal;
import java.sql.Array;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Struct;
import java.sql.Types;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import oracle.jdbc.OracleTypes;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Calls a legacy procedure exactly as the legacy app did (IT only: needs the TEST THE schema).
 *
 * <p>Every IN parameter is bound from {@code inputs} by name (missing = NULL), as legacy bound its bean's
 * strings; OUT parameters are read back with {@code getString}; a REF CURSOR is read by column label, a closed
 * cursor (ORA-17062: the proc never opened it) being no rows, as in legacy. A STRUCT IN parameter is built from
 * the inputs named {@code P_<ATTRIBUTE>} (the tombstone object takes the same names as the MAINLINE parameters);
 * STRUCT / ARRAY outputs are read through {@code ALL_TYPE_ATTRS}. The call runs on the connection of the current
 * Spring transaction ({@link JdbcTemplate} + DataSourceUtils), so it is rolled back with it.
 */
public final class LegacyProcCaller {

  private final JdbcTemplate jdbc;
  private final Map<String, List<String>> typeAttrs = new HashMap<>();
  private final Map<String, String> elementTypes = new HashMap<>();

  public LegacyProcCaller(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public LegacyResult call(ProcSignature sig, Map<String, ?> inputs) {
    Map<String, Object> in = new HashMap<>();
    inputs.forEach((k, v) -> in.put(k.toUpperCase(Locale.ROOT), v));
    return jdbc.execute((ConnectionCallback<LegacyResult>) con -> call(con, sig, in));
  }

  private LegacyResult call(Connection con, ProcSignature sig, Map<String, Object> in) throws SQLException {
    try (CallableStatement cs = con.prepareCall(sig.callSql())) {
      List<Param> ps = sig.params();
      for (int i = 0; i < ps.size(); i++) bind(con, cs, i + 1, ps.get(i), in);
      cs.execute();
      Map<String, String> outs = new LinkedHashMap<>();
      Map<String, List<Map<String, String>>> cursors = new LinkedHashMap<>();
      for (int i = 0; i < ps.size(); i++) {
        Param p = ps.get(i);
        if (!p.out()) continue;
        int pos = i + 1;
        switch (p.kind()) {
          case VARCHAR -> outs.put(p.name(), cs.getString(pos));
          case NUMBER -> outs.put(p.name(), ParityValues.text(cs.getBigDecimal(pos)));
          case BLOB -> outs.put(p.name(), cs.getObject(pos) == null ? null : "(blob)");
          case CURSOR -> cursors.put(p.name(), cursor(cs, pos));
          case STRUCT -> {
            Object o = cs.getObject(pos);
            if (o instanceof Struct s) {
              List<String> names = attrs(con, p.typeName());
              Object[] values = s.getAttributes();
              for (int a = 0; a < values.length && a < names.size(); a++) {
                outs.put("P_" + names.get(a), ParityValues.text(values[a]));
              }
            }
          }
          case ARRAY -> cursors.put(p.name(), array(con, cs.getArray(pos), p.typeName()));
        }
      }
      return new LegacyResult(outs, cursors);
    }
  }

  private void bind(Connection con, CallableStatement cs, int pos, Param p, Map<String, Object> in)
      throws SQLException {
    Object v = in.get(p.name());
    if (p.in()) {
      switch (p.kind()) {
        case VARCHAR -> {
          if (v == null) cs.setNull(pos, Types.VARCHAR);
          else cs.setString(pos, String.valueOf(v));
        }
        case NUMBER -> {
          if (v == null || String.valueOf(v).isBlank()) cs.setNull(pos, Types.NUMERIC);
          else cs.setBigDecimal(pos, new BigDecimal(String.valueOf(v).trim()));
        }
        case BLOB -> cs.setNull(pos, Types.BLOB);
        case CURSOR -> { }
        case STRUCT -> {
          List<String> names = attrs(con, p.typeName());
          Object[] values = new Object[names.size()];
          for (int a = 0; a < names.size(); a++) {
            Object av = in.get("P_" + names.get(a));
            values[a] = av == null ? null : String.valueOf(av);
          }
          cs.setObject(pos, con.createStruct(p.typeName(), values));
        }
        case ARRAY -> cs.setNull(pos, Types.ARRAY, p.typeName());
      }
    }
    if (p.out()) {
      switch (p.kind()) {
        case VARCHAR -> cs.registerOutParameter(pos, Types.VARCHAR);
        case NUMBER -> cs.registerOutParameter(pos, Types.NUMERIC);
        case BLOB -> cs.registerOutParameter(pos, Types.BLOB);
        case CURSOR -> cs.registerOutParameter(pos, OracleTypes.CURSOR);
        case STRUCT -> cs.registerOutParameter(pos, Types.STRUCT, p.typeName());
        case ARRAY -> cs.registerOutParameter(pos, Types.ARRAY, p.typeName());
      }
    }
  }

  private static List<Map<String, String>> cursor(CallableStatement cs, int pos) throws SQLException {
    List<Map<String, String>> rows = new ArrayList<>();
    ResultSet rs;
    try {
      rs = (ResultSet) cs.getObject(pos);
    } catch (SQLException e) {
      if (e.getErrorCode() == 17062 || String.valueOf(e.getMessage()).contains("17062")) return rows;
      throw e;
    }
    if (rs == null) return rows;
    try (rs) {
      ResultSetMetaData md = rs.getMetaData();
      while (rs.next()) {
        Map<String, String> row = new LinkedHashMap<>();
        for (int c = 1; c <= md.getColumnCount(); c++) {
          row.put(md.getColumnLabel(c).toUpperCase(Locale.ROOT), rs.getString(c));
        }
        rows.add(row);
      }
    } catch (SQLException e) {
      if (e.getErrorCode() != 17062) throw e;
    }
    return rows;
  }

  private List<Map<String, String>> array(Connection con, Array array, String typeName) throws SQLException {
    List<Map<String, String>> rows = new ArrayList<>();
    if (array == null) return rows;
    Object[] elements = (Object[]) array.getArray();
    List<String> names = null;
    for (Object el : elements) {
      Map<String, String> row = new LinkedHashMap<>();
      if (el instanceof Struct s) {
        if (names == null) names = attrs(con, elementType(con, typeName));
        Object[] values = s.getAttributes();
        for (int a = 0; a < values.length; a++) {
          row.put(a < names.size() ? names.get(a) : "ATTR" + (a + 1), ParityValues.text(values[a]));
        }
      } else {
        row.put("VALUE", ParityValues.text(el));
      }
      rows.add(row);
    }
    return rows;
  }

  private List<String> attrs(Connection con, String typeName) throws SQLException {
    String key = typeName.toUpperCase(Locale.ROOT);
    List<String> cached = typeAttrs.get(key);
    if (cached != null) return cached;
    String[] ot = ownerAndName(key);
    List<String> names = new ArrayList<>();
    try (PreparedStatement ps = con.prepareStatement(
        "SELECT attr_name FROM all_type_attrs WHERE owner = ? AND type_name = ? ORDER BY attr_no")) {
      ps.setString(1, ot[0]);
      ps.setString(2, ot[1]);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) names.add(rs.getString(1).toUpperCase(Locale.ROOT));
      }
    }
    if (names.isEmpty()) throw new SQLException("No attributes for type " + typeName + " (ALL_TYPE_ATTRS)");
    typeAttrs.put(key, names);
    return names;
  }

  private String elementType(Connection con, String collectionType) throws SQLException {
    String key = collectionType.toUpperCase(Locale.ROOT);
    String cached = elementTypes.get(key);
    if (cached != null) return cached;
    String[] ot = ownerAndName(key);
    try (PreparedStatement ps = con.prepareStatement(
        "SELECT elem_type_owner, elem_type_name FROM all_coll_types WHERE owner = ? AND type_name = ?")) {
      ps.setString(1, ot[0]);
      ps.setString(2, ot[1]);
      try (ResultSet rs = ps.executeQuery()) {
        if (!rs.next()) throw new SQLException("No collection type " + collectionType);
        String el = rs.getString(1) + "." + rs.getString(2);
        elementTypes.put(key, el);
        return el;
      }
    }
  }

  private static String[] ownerAndName(String typeName) {
    int dot = typeName.indexOf('.');
    return dot < 0 ? new String[] {"THE", typeName} : new String[] {typeName.substring(0, dot), typeName.substring(dot + 1)};
  }

  /** Checks the descriptor's parameter count against {@code ALL_ARGUMENTS}; returns a problem text or null. */
  public String checkArity(ProcSignature sig) {
    Integer n = jdbc.query("SELECT COUNT(*) FROM all_arguments WHERE owner = 'THE' AND package_name = ?"
            + " AND object_name = ? AND data_level = 0 AND argument_name IS NOT NULL GROUP BY overload"
            + " ORDER BY overload NULLS FIRST",
        rs -> rs.next() ? rs.getInt(1) : null, sig.pkg(), sig.proc());
    if (n == null) return "not found in ALL_ARGUMENTS (no grant or dropped)";
    return n == sig.params().size() ? null
        : "ALL_ARGUMENTS has " + n + " parameters, the parameter file " + sig.params().size();
  }
}
