package ca.bc.gov.nrs.results.api.parity.legacy;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * The positional parameter list of one legacy PL/SQL procedure, as the legacy app bound it.
 *
 * <p>Files live in {@code src/test/resources/parity/legacy-procs/<PACKAGE>.txt}. Most were generated from
 * the nr-results package descriptors ({@code data/pkgdefinitions/*.java}: exactly what legacy bound, by
 * position; descriptor names can differ from the database's, see RESULTS_110); procedures the screens
 * called directly (RESULTS_TOMBSTONE, RESULTS_313, RESULTS_317, RESULTS_521) were generated from the
 * nr-mof-db package specs. Format, one parameter per line under a {@code [PROCEDURE]} header:
 * {@code NAME KIND MODE} with KIND {@code VARCHAR | NUMBER | CURSOR | BLOB | STRUCT:<type> | ARRAY:<type>}
 * and MODE {@code IN | OUT | INOUT}.
 */
public record ProcSignature(String pkg, String proc, List<Param> params) {

  public enum Kind { VARCHAR, NUMBER, CURSOR, BLOB, STRUCT, ARRAY }

  public enum Mode {
    IN, OUT, INOUT;

    boolean in() {
      return this != OUT;
    }

    boolean out() {
      return this != IN;
    }
  }

  /** One parameter; {@code typeName} is the Oracle type of a STRUCT / ARRAY, else null. */
  public record Param(String name, Kind kind, String typeName, Mode mode) {
    public boolean in() {
      return mode.in();
    }

    public boolean out() {
      return mode.out();
    }
  }

  public ProcSignature {
    pkg = pkg.toUpperCase(Locale.ROOT);
    proc = proc.toUpperCase(Locale.ROOT);
    params = List.copyOf(params);
  }

  /** {@code {call THE.PKG.PROC(?,...)}}. */
  public String callSql() {
    String marks = params.stream().map(p -> "?").collect(Collectors.joining(","));
    return "{call THE." + pkg + "." + proc + "(" + marks + ")}";
  }

  public boolean has(String name) {
    return params.stream().anyMatch(p -> p.name().equals(name.toUpperCase(Locale.ROOT)));
  }

  /** Loads {@code parity/legacy-procs/<pkg>.txt} from the test classpath. */
  public static ProcSignature load(String pkg, String proc) {
    String resource = "parity/legacy-procs/" + pkg.toUpperCase(Locale.ROOT) + ".txt";
    try (InputStream in = ProcSignature.class.getClassLoader().getResourceAsStream(resource)) {
      if (in == null) throw new IllegalArgumentException("No parameter file " + resource);
      ProcSignature s = parse(pkg, new String(in.readAllBytes(), StandardCharsets.UTF_8))
          .get(proc.toUpperCase(Locale.ROOT));
      if (s == null) throw new IllegalArgumentException("No [" + proc + "] in " + resource);
      return s;
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }

  /** Parses a parameter file into its procedures, in file order. */
  public static Map<String, ProcSignature> parse(String pkg, String text) {
    Map<String, List<Param>> byProc = new LinkedHashMap<>();
    List<Param> current = null;
    int lineNo = 0;
    for (String raw : text.split("\\R")) {
      lineNo++;
      String line = raw.strip();
      if (line.isEmpty() || line.startsWith("#")) continue;
      if (line.startsWith("[") && line.endsWith("]")) {
        current = new ArrayList<>();
        byProc.put(line.substring(1, line.length() - 1).strip().toUpperCase(Locale.ROOT), current);
        continue;
      }
      if (current == null) throw new IllegalArgumentException(pkg + ":" + lineNo + " parameter before [PROCEDURE]");
      String[] w = line.split("\\s+");
      if (w.length != 3) throw new IllegalArgumentException(pkg + ":" + lineNo + " expected NAME KIND MODE: " + line);
      String kindText = w[1].toUpperCase(Locale.ROOT);
      String typeName = null;
      int colon = kindText.indexOf(':');
      if (colon > 0) {
        typeName = kindText.substring(colon + 1);
        kindText = kindText.substring(0, colon);
      }
      Kind kind = Kind.valueOf(kindText);
      if ((kind == Kind.STRUCT || kind == Kind.ARRAY) && (typeName == null || typeName.isBlank())) {
        throw new IllegalArgumentException(pkg + ":" + lineNo + " " + kind + " needs a type name");
      }
      String name = w[0].toUpperCase(Locale.ROOT);
      if (current.stream().anyMatch(p -> p.name().equals(name))) {
        throw new IllegalArgumentException(pkg + ":" + lineNo + " duplicate parameter " + name);
      }
      current.add(new Param(name, kind, typeName, Mode.valueOf(w[2].toUpperCase(Locale.ROOT))));
    }
    Map<String, ProcSignature> out = new LinkedHashMap<>();
    byProc.forEach((proc, params) -> out.put(proc, new ProcSignature(pkg, proc, params)));
    return out;
  }
}
