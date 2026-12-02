package ca.bc.gov.nrs.results.api.report;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.io.support.ResourcePatternResolver;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * The reports this application can run: every {@code reports/results/<id>/report.json} on the
 * classpath, read once at startup into an immutable list (docs/reports.md "Layout"). Folders whose
 * name starts with {@code _} ({@code _shared}, {@code _images}) are resources, not reports.
 *
 * <p>Each file is validated ({@link #validate}). The application skips (and logs) an invalid
 * report rather than failing to start; {@code ReportTemplatesTest} fails the build on any.
 */
public final class ReportCatalog {

  private static final Logger LOG = LoggerFactory.getLogger(ReportCatalog.class);

  /** Where the application's reports live. */
  public static final String DEFAULT_LOCATION = "classpath*:reports/results/*/report.json";

  private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]+");
  private static final Pattern PROMPT_NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");
  private static final Pattern FILE = Pattern.compile("[A-Za-z0-9_.-]+\\.jrxml");
  private static final Pattern SQL_START = Pattern.compile("(?is)\\s*(select|with)\\b.*");

  private static final JsonMapper JSON = JsonMapper.builder()
      .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
      .disable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
      .build();

  private final Map<String, ReportDefinition> byId;

  private ReportCatalog(List<ReportDefinition> reports) {
    Map<String, ReportDefinition> map = new LinkedHashMap<>();
    reports.stream()
        .sorted(Comparator.comparing(ReportDefinition::group).thenComparing(ReportDefinition::title))
        .forEach(r -> map.put(r.id().toUpperCase(Locale.ROOT), r));
    this.byId = java.util.Collections.unmodifiableMap(map);
  }

  /**
   * Reads every {@code report.json} matching {@code locationPattern}.
   *
   * @param strict true: any invalid report throws (tests); false: it is logged and skipped (startup)
   */
  public static ReportCatalog load(String locationPattern, boolean strict) {
    ResourcePatternResolver resolver = new PathMatchingResourcePatternResolver(ReportCatalog.class.getClassLoader());
    Resource[] files;
    try {
      files = resolver.getResources(locationPattern);
    } catch (IOException ex) {
      throw new IllegalStateException("Cannot scan " + locationPattern, ex);
    }
    List<ReportDefinition> reports = new ArrayList<>();
    Set<String> ids = new HashSet<>();
    List<String> errors = new ArrayList<>();
    for (Resource file : files) {
      String folder = folderName(file);
      if (folder == null || folder.startsWith("_")) continue;
      try {
        ReportDefinition def = read(file, folder);
        List<String> problems = validate(def);
        if (!ids.add(def.id().toUpperCase(Locale.ROOT))) problems.add("duplicate report id " + def.id());
        if (problems.isEmpty()) {
          reports.add(def);
        } else {
          errors.add(folder + "/report.json: " + String.join("; ", problems));
        }
      } catch (IOException | RuntimeException ex) {
        errors.add(folder + "/report.json: " + ex);
      }
    }
    if (!errors.isEmpty()) {
      if (strict) throw new IllegalStateException("Invalid report definitions:\n" + String.join("\n", errors));
      errors.forEach(e -> LOG.error("Report skipped, invalid definition: {}", e));
    }
    LOG.info("Report catalog: {} report(s) from {}", reports.size(), locationPattern);
    return new ReportCatalog(reports);
  }

  /** An empty catalog (tests). */
  public static ReportCatalog empty() {
    return new ReportCatalog(List.of());
  }

  /** Every report, by group then title. */
  public List<ReportDefinition> reports() {
    return List.copyOf(byId.values());
  }

  /** A report by id (case-insensitive). */
  public Optional<ReportDefinition> find(String id) {
    return id == null ? Optional.empty() : Optional.ofNullable(byId.get(id.toUpperCase(Locale.ROOT)));
  }

  private static ReportDefinition read(Resource file, String folder) throws IOException {
    Json json;
    try (InputStream in = file.getInputStream()) {
      json = JSON.readValue(in, Json.class);
    }
    return new ReportDefinition(json.id(), json.title(), json.group(), json.formats(), json.main(),
        json.subreports(), json.legacyLocation(), json.prompts(), file.createRelative("./"));
  }

  /** The report.json shape (docs/reports.md). */
  record Json(String id, String title, String group, List<ReportFormat> formats, String main,
      List<String> subreports, String legacyLocation, List<ReportPrompt> prompts) {}

  /** Every problem with a definition: blank fields, missing files, malformed prompts. Empty when valid. */
  static List<String> validate(ReportDefinition def) {
    List<String> p = new ArrayList<>();
    if (def.id() == null || !ID.matcher(def.id()).matches()) {
      p.add("id must be letters, digits, '_' or '-' (got " + def.id() + ")");
    } else if (def.folder() != null && !def.id().equals(folderName(def.folder()))) {
      p.add("id " + def.id() + " must equal its folder name " + folderName(def.folder()));
    }
    if (blank(def.title())) p.add("title is required");
    if (blank(def.group())) p.add("group is required");
    if (def.formats().isEmpty() || def.formats().contains(null)) p.add("formats must list PDF and/or CSV");
    if (def.main() == null || !FILE.matcher(def.main()).matches()) {
      p.add("main must be a .jrxml file name");
    } else if (!exists(def, def.main())) {
      p.add("main " + def.main() + " not found in the folder");
    }
    for (String sub : def.subreports()) {
      if (sub == null || !FILE.matcher(sub).matches()) p.add("subreport " + sub + " must be a .jrxml file name");
      else if (!exists(def, sub)) p.add("subreport " + sub + " not found in the folder");
    }
    Set<String> names = new HashSet<>();
    for (ReportPrompt prompt : def.prompts()) {
      String n = prompt == null ? null : prompt.name();
      if (n == null || !PROMPT_NAME.matcher(n).matches()) {
        p.add("prompt name " + n + " is not a parameter name");
        continue;
      }
      if (!names.add(n)) p.add("prompt " + n + " is listed twice");
      if (ReportEngineParameters.isReserved(n)) p.add("prompt " + n + " is an engine/JasperReports parameter");
      if (blank(prompt.label())) p.add("prompt " + n + " needs a label");
      if (prompt.type() == null) {
        p.add("prompt " + n + " needs a type");
        continue;
      }
      ReportPrompt.Options o = prompt.options();
      if (prompt.type() == PromptType.LIST) {
        boolean hasSql = o != null && !blank(o.sql());
        boolean hasValues = o != null && o.values() != null && !o.values().isEmpty();
        if (hasSql == hasValues) p.add("LIST prompt " + n + " needs options.sql or options.values (one of them)");
        if (hasSql && (!SQL_START.matcher(o.sql()).matches() || o.sql().contains(";"))) {
          p.add("prompt " + n + " options.sql must be one SELECT (no ';')");
        }
        if (hasValues && o.values().stream().anyMatch(v -> v == null || v.value() == null || blank(v.label()))) {
          p.add("prompt " + n + " options.values need value and label");
        }
      } else if (o != null) {
        p.add("prompt " + n + " has options but is not a LIST");
      }
      if (prompt.multi() && prompt.type() != PromptType.LIST) p.add("prompt " + n + ": only a LIST can be multi");
      if (prompt.type() == PromptType.OPERATOR && prompt.defaultValue() != null
          && !PromptType.isOperator(prompt.defaultValue())) {
        p.add("prompt " + n + " default must be one of = < <= > >=");
      }
    }
    return p;
  }

  private static boolean exists(ReportDefinition def, String file) {
    try {
      return def.folder() != null && def.folder().createRelative(file).exists();
    } catch (IOException ex) {
      return false;
    }
  }

  /** The last folder of a resource's path: {@code .../reports/results/RDD001/report.json} → {@code RDD001}. */
  static String folderName(Resource resource) {
    try {
      String path = resource.getURL().getPath();
      if (path.endsWith("/")) path = path.substring(0, path.length() - 1);
      else path = path.substring(0, path.lastIndexOf('/'));
      return path.substring(path.lastIndexOf('/') + 1);
    } catch (IOException ex) {
      return null;
    }
  }

  private static boolean blank(String s) {
    return s == null || s.isBlank();
  }
}
