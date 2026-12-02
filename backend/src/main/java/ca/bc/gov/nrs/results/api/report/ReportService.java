package ca.bc.gov.nrs.results.api.report;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.ReportGenerationException;
import ca.bc.gov.nrs.results.api.exception.ReportNotFoundException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import net.sf.jasperreports.engine.JRException;
import net.sf.jasperreports.engine.JRParameter;
import net.sf.jasperreports.engine.JRQuery;
import net.sf.jasperreports.engine.JasperCompileManager;
import net.sf.jasperreports.engine.JasperExportManager;
import net.sf.jasperreports.engine.JasperFillManager;
import net.sf.jasperreports.engine.JasperPrint;
import net.sf.jasperreports.engine.JasperReport;
import net.sf.jasperreports.engine.SimpleJasperReportsContext;
import net.sf.jasperreports.engine.export.JRCsvExporter;
import net.sf.jasperreports.engine.fill.JRSwapFileVirtualizer;
import net.sf.jasperreports.engine.query.JRJdbcQueryExecuterFactory;
import net.sf.jasperreports.engine.util.JRSaver;
import net.sf.jasperreports.engine.util.JRSwapFile;
import net.sf.jasperreports.export.SimpleExporterInput;
import net.sf.jasperreports.export.SimpleWriterExporterOutput;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * In-process JasperReports engine for the legacy JCRS RESULTS reports (docs/reports.md), after
 * nr-hbs's HbsReportService and nr-fta's report setup:
 *
 * <ul>
 *   <li>The catalog is {@link ReportCatalog} ({@code reports/results/<id>/report.json}).</li>
 *   <li>On first use (or at startup, {@link #warmUp}) a report's main JRXML and subreports are
 *       compiled, and the subreports plus every {@code _shared/*.jrxml} saved as {@code .jasper} into
 *       a scratch folder {@code <work-dir>/<id>/} passed as {@code SUBREPORT_DIR}; {@code _images/}
 *       is copied to {@code <work-dir>/_images/} and passed as {@code IMAGE_DIR}. The compiled main
 *       report is cached.</li>
 *   <li>Fills run on a connection of the application datasource, used read-only (every report
 *       query is a plain SELECT, no PL/SQL), with a JDBC query timeout, a swap-file virtualizer so
 *       large extracts don't fill the heap, and at most {@code max-concurrent} fills at a time.</li>
 *   <li>Prompt values are converted by {@link ReportParameterConverter}; the identity parameters
 *       ({@code P_USER_ID}, {@code P_USER_CLIENTS}, {@code P_IS_MINISTRY}) come from the token
 *       ({@link ReportCaller}), never from the request.</li>
 *   <li>PDF through the default exporter (OpenPDF), CSV through {@link JRCsvExporter} with its
 *       defaults ("," and newline, UTF-8), as JCRS: no legacy report set CSV export properties.</li>
 * </ul>
 */
@Service
public class ReportService {

  private static final Logger LOG = LoggerFactory.getLogger(ReportService.class);

  /** Shared subreports and images, used by every report whatever catalog it comes from. */
  static final String SHARED_PATTERN = "classpath*:reports/results/_shared/*.jrxml";
  static final String IMAGES_PATTERN = "classpath*:reports/results/_images/*";
  static final String SUBREPORT_EXT = ".jasper";

  /** Legacy RSLT_REPORT_PACKAGE.p_mapview_url_base = CRS_GET_MAPVIEW_URL('1', 'RESULTSRPT'). */
  static final String MAPVIEW_SQL = "SELECT report_parameter_value FROM the.report_group_parameter"
      + " WHERE report_parameter_id = 1 AND report_group_action_code = 'RESULTSRPT'";

  private final ReportCatalog catalog;
  private final DataSource dataSource;
  private final JdbcTemplate jdbc;
  private final Path workDir;
  private final Semaphore fills;
  private final int queueTimeoutSeconds;
  private final int queryTimeoutSeconds;
  private final boolean warmCompile;
  private final String configuredMapviewUrl;
  private volatile String mapviewUrl;
  private final SimpleJasperReportsContext context = new SimpleJasperReportsContext();
  private final ConcurrentHashMap<String, JasperReport> compiled = new ConcurrentHashMap<>();
  private volatile Map<String, JasperReport> shared;
  private volatile boolean imagesStaged;
  /** The report map hook (P_MAP_RENDERER); null = map images are left out. */
  private volatile java.util.function.BiFunction<String, String, java.awt.Image> mapRenderer;

  public ReportService(ReportCatalog catalog, DataSource dataSource,
      @Value("${results.reports.work-dir:${java.io.tmpdir}/results-reports}") String workDir,
      @Value("${results.reports.max-concurrent:2}") int maxConcurrent,
      @Value("${results.reports.queue-timeout-seconds:60}") int queueTimeoutSeconds,
      @Value("${results.reports.query-timeout-seconds:240}") int queryTimeoutSeconds,
      @Value("${results.reports.warm-compile:true}") boolean warmCompile,
      @Value("${results.mapview.url:}") String mapviewUrl) {
    this.catalog = catalog;
    this.dataSource = dataSource;
    this.jdbc = new JdbcTemplate(dataSource);
    this.jdbc.setQueryTimeout(queryTimeoutSeconds);
    this.workDir = Path.of(workDir).toAbsolutePath();
    this.fills = new Semaphore(Math.max(1, maxConcurrent), true);
    this.queueTimeoutSeconds = queueTimeoutSeconds;
    this.queryTimeoutSeconds = queryTimeoutSeconds;
    this.warmCompile = warmCompile;
    this.configuredMapviewUrl = mapviewUrl == null ? "" : mapviewUrl.trim();
    context.setProperty(JRJdbcQueryExecuterFactory.PROPERTY_JDBC_QUERY_TIMEOUT, String.valueOf(queryTimeoutSeconds));
    context.setProperty(JRJdbcQueryExecuterFactory.PROPERTY_JDBC_FETCH_SIZE, "500");
  }

  /** The live map renderer passed as {@code P_MAP_RENDERER} to the reports that declare it. */
  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setMapRenderer(java.util.function.BiFunction<String, String, java.awt.Image> mapRenderer) {
    this.mapRenderer = mapRenderer;
  }

  // ------------------------------------------------------------ catalog

  public List<ReportDefinition> reports() {
    return catalog.reports();
  }

  public ReportDefinition definition(String reportId) {
    return catalog.find(reportId).orElseThrow(() -> new ReportNotFoundException(reportId));
  }

  /**
   * The choices of a LIST prompt (its {@code options.sql} run with no binds, or its static
   * {@code options.values}) or of an OPERATOR prompt (legacy {@code lov_operators}). Cached for the
   * {@code reportOptions} cache's expiry (5 minutes, as code lists).
   */
  @Cacheable(cacheNames = "reportOptions", key = "#reportId.toUpperCase() + '/' + #promptName")
  public List<PromptOption> options(String reportId, String promptName) {
    ReportDefinition def = definition(reportId);
    ReportPrompt prompt = def.prompt(promptName);
    if (prompt == null) throw new ReportNotFoundException(reportId + "/" + promptName);
    if (prompt.type() == PromptType.OPERATOR) return PromptType.OPERATORS;
    if (prompt.type() != PromptType.LIST || prompt.options() == null) return List.of();
    if (prompt.options().values() != null && !prompt.options().values().isEmpty()) {
      return List.copyOf(prompt.options().values());
    }
    return jdbc.query(prompt.options().sql(), (rs, i) -> {
      String value = rs.getString(1);
      String label = rs.getMetaData().getColumnCount() > 1 ? rs.getString(2) : value;
      return new PromptOption(value, label == null ? value : label);
    });
  }

  // ------------------------------------------------------------ run

  /** Runs a report for {@code caller} and exports it. */
  public ReportFile run(String reportId, String format, Map<String, ?> prompts, ReportCaller caller) {
    ReportDefinition def = definition(reportId);
    ReportFormat fmt = format == null || format.isBlank() ? def.defaultFormat() : ReportFormat.parse(format);
    if (fmt == null || !def.formats().contains(fmt)) {
      throw new ReportPromptException(List.of(RuleViolation.fieldError("format",
          ReportParameterConverter.INVALID, "Format")));
    }
    JasperReport report = compiled(def);
    Map<String, Object> params = new HashMap<>(ReportParameterConverter.convert(def, report, prompts));
    params.putAll(engineParameters(def, report, caller));

    boolean acquired;
    try {
      acquired = fills.tryAcquire(queueTimeoutSeconds, TimeUnit.SECONDS);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      acquired = false;
    }
    if (!acquired) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
          "Too many reports are running. Try again in a few minutes.");
    }
    long start = System.currentTimeMillis();
    JRSwapFileVirtualizer virtualizer = null;
    try {
      Path swap = Files.createDirectories(workDir.resolve("_swap"));
      virtualizer = new JRSwapFileVirtualizer(100, new JRSwapFile(swap.toString(), 4096, 256), true);
      params.put(JRParameter.REPORT_VIRTUALIZER, virtualizer);
      JasperPrint print = fill(report, params);
      virtualizer.setReadOnly(true);
      if (print.getPages().isEmpty()) {
        throw new BusinessRuleException(RuleViolation.error("results.report.empty"));
      }
      byte[] body = export(print, fmt);
      LOG.info("Report {} ({}) for {}: {} page(s), {} bytes in {} ms", def.id(), fmt, caller.userId(),
          print.getPages().size(), body.length, System.currentTimeMillis() - start);
      return new ReportFile(body, def.filename(fmt), fmt.mediaType(), print.getPages().size());
    } catch (IOException ex) {
      throw new ReportGenerationException("Report " + def.id() + " could not be produced", ex);
    } finally {
      if (virtualizer != null) virtualizer.cleanup();
      fills.release();
    }
  }

  private JasperPrint fill(JasperReport report, Map<String, Object> params) {
    try (Connection connection = dataSource.getConnection()) {
      // Every report query is a plain SELECT (docs/reports.md: no PL/SQL); the hint makes that explicit.
      connection.setReadOnly(true);
      try {
        return JasperFillManager.getInstance(context).fill(report, params, connection);
      } finally {
        if (!connection.getAutoCommit()) connection.rollback();
      }
    } catch (JRException ex) {
      throw new ReportGenerationException("Report " + report.getName() + " could not be filled", ex);
    } catch (SQLException ex) {
      throw new ReportGenerationException("Database unavailable for report " + report.getName(), ex);
    }
  }

  private byte[] export(JasperPrint print, ReportFormat format) {
    try {
      if (format == ReportFormat.PDF) {
        return JasperExportManager.getInstance(context).exportToPdf(print);
      }
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      JRCsvExporter exporter = new JRCsvExporter(context);
      exporter.setExporterInput(new SimpleExporterInput(print));
      exporter.setExporterOutput(new SimpleWriterExporterOutput(out, StandardCharsets.UTF_8.name()));
      exporter.exportReport();
      return out.toByteArray();
    } catch (JRException ex) {
      throw new ReportGenerationException("Report " + print.getName() + " could not be exported", ex);
    }
  }

  /** {@code SUBREPORT_DIR}, {@code IMAGE_DIR}, identity and MapView parameters (ReportEngineParameters). */
  Map<String, Object> engineParameters(ReportDefinition def, JasperReport report, ReportCaller caller) {
    Map<String, Object> p = new LinkedHashMap<>();
    p.put(ReportEngineParameters.SUBREPORT_DIR, workDir.resolve(def.id()) + java.io.File.separator);
    p.put(ReportEngineParameters.SUBREPORT_EXT, SUBREPORT_EXT);
    p.put(ReportEngineParameters.IMAGE_DIR, workDir.resolve("_images") + java.io.File.separator);
    p.put(ReportEngineParameters.P_USER_ID, caller.userId());
    p.put(ReportEngineParameters.P_USER_CLIENTS, caller.clients());
    p.put(ReportEngineParameters.P_IS_MINISTRY, caller.ministry());
    if (declares(report, ReportEngineParameters.P_MAPVIEW_URL)) {
      p.put(ReportEngineParameters.P_MAPVIEW_URL, mapviewUrl());
    }
    if (mapRenderer != null && declares(report, ReportEngineParameters.P_MAP_RENDERER)) {
      p.put(ReportEngineParameters.P_MAP_RENDERER, mapRenderer);
    }
    return p;
  }

  private static boolean declares(JasperReport report, String name) {
    for (JRParameter p : report.getParameters()) {
      if (p.getName().equals(name)) return true;
    }
    return false;
  }

  /** {@code results.mapview.url}, else the legacy REPORT_GROUP_PARAMETER row (read once), else "". */
  String mapviewUrl() {
    if (!configuredMapviewUrl.isEmpty()) return configuredMapviewUrl;
    String url = mapviewUrl;
    if (url == null) {
      try {
        List<String> rows = jdbc.queryForList(MAPVIEW_SQL, String.class);
        url = rows.isEmpty() || rows.get(0) == null ? "" : rows.get(0);
      } catch (RuntimeException ex) {
        LOG.warn("MapView URL not configured and not readable from REPORT_GROUP_PARAMETER: {}", ex.getMessage());
        url = "";
      }
      mapviewUrl = url;
    }
    return url;
  }

  // ------------------------------------------------------------ compile

  /** The compiled main report, its subreports staged in its scratch folder; compiled once. */
  public JasperReport compiled(ReportDefinition def) {
    return compiled.computeIfAbsent(def.id(), id -> compile(def));
  }

  private JasperReport compile(ReportDefinition def) {
    long start = System.currentTimeMillis();
    try {
      stageImages();
      Path dir = Files.createDirectories(workDir.resolve(def.id()));
      for (Map.Entry<String, JasperReport> s : shared().entrySet()) {
        JRSaver.saveObject(s.getValue(), dir.resolve(s.getKey() + SUBREPORT_EXT).toFile());
      }
      for (String sub : def.subreports()) {
        JRSaver.saveObject(compile(def.folder().createRelative(sub)),
            dir.resolve(baseName(sub) + SUBREPORT_EXT).toFile());
      }
      JasperReport main = compile(def.folder().createRelative(def.main()));
      LOG.info("Compiled report {} with {} subreport(s) in {} ms", def.id(), def.subreports().size(),
          System.currentTimeMillis() - start);
      return main;
    } catch (IOException | JRException ex) {
      LOG.error("Report {} could not be compiled", def.id(), ex);
      throw new ReportGenerationException("Report " + def.id() + " could not be compiled", ex);
    }
  }

  private JasperReport compile(Resource jrxml) throws IOException, JRException {
    try (InputStream in = jrxml.getInputStream()) {
      return JasperCompileManager.getInstance(context).compile(in);
    } catch (JRException ex) {
      throw new JRException("Compiling " + jrxml.getFilename() + ": " + ex.getMessage(), ex);
    }
  }

  private Map<String, JasperReport> shared() throws IOException, JRException {
    Map<String, JasperReport> s = shared;
    if (s == null) {
      synchronized (this) {
        if (shared == null) {
          Map<String, JasperReport> m = new LinkedHashMap<>();
          for (Resource r : resources(SHARED_PATTERN)) {
            m.put(baseName(r.getFilename()), compile(r));
          }
          shared = Map.copyOf(m);
        }
        s = shared;
      }
    }
    return s;
  }

  private void stageImages() throws IOException {
    if (imagesStaged) return;
    synchronized (this) {
      if (imagesStaged) return;
      Path dir = Files.createDirectories(workDir.resolve("_images"));
      for (Resource r : resources(IMAGES_PATTERN)) {
        if (r.getFilename() == null || r.getFilename().isEmpty() || !r.isReadable()) continue;
        try (InputStream in = r.getInputStream()) {
          Files.copy(in, dir.resolve(r.getFilename()), StandardCopyOption.REPLACE_EXISTING);
        }
      }
      imagesStaged = true;
    }
  }

  static Resource[] resources(String pattern) throws IOException {
    return new PathMatchingResourcePatternResolver(ReportService.class.getClassLoader()).getResources(pattern);
  }

  static String baseName(String file) {
    int dot = file.lastIndexOf('.');
    return dot < 0 ? file : file.substring(0, dot);
  }

  /**
   * Compiles every catalogued report in the background once the application is up, so the first
   * user doesn't wait and template errors show in the log at deploy time. Never fails startup.
   */
  @EventListener(ApplicationReadyEvent.class)
  public void warmUp() {
    if (!warmCompile || catalog.reports().isEmpty()) return;
    Thread.ofVirtual().name("report-warm-compile").start(() -> {
      int ok = 0;
      for (ReportDefinition def : catalog.reports()) {
        try {
          List<String> problems = check(def, compiled(def));
          if (!problems.isEmpty()) LOG.error("Report {}: {}", def.id(), String.join("; ", problems));
          ok++;
        } catch (RuntimeException ex) {
          LOG.error("Report {} failed to compile: {}", def.id(), ex.getMessage());
        }
      }
      LOG.info("Report warm-up: {} of {} report(s) compiled", ok, catalog.reports().size());
    });
  }

  // ------------------------------------------------------------ checks

  /**
   * Contract checks between a report.json and its compiled main report (docs/reports.md), used by
   * the template unit test and the warm-up: every prompt is a parameter of the main report, of a
   * class its type can be converted to; engine parameters have their classes. Empty when fine.
   */
  public static List<String> check(ReportDefinition def, JasperReport main) {
    List<String> problems = new ArrayList<>();
    Map<String, JRParameter> params = new HashMap<>();
    for (JRParameter p : main.getParameters()) params.put(p.getName(), p);
    for (ReportPrompt prompt : def.prompts()) {
      JRParameter p = params.get(prompt.name());
      if (p == null) {
        problems.add("prompt " + prompt.name() + " is not a parameter of " + def.main());
        continue;
      }
      Class<?> c = p.getValueClass();
      boolean fits = switch (prompt.type()) {
        case LIST -> prompt.multi() ? Collection.class.isAssignableFrom(c) : isScalar(c);
        case DATE -> c == java.util.Date.class || c == java.sql.Date.class || c == java.sql.Timestamp.class
            || c == java.time.LocalDate.class || c == java.time.LocalDateTime.class || c == String.class;
        case BOOLEAN -> c == Boolean.class || c == String.class;
        case OPERATOR -> c == String.class;
        case NUMBER, TEXT -> isScalar(c);
      };
      if (!fits) {
        problems.add("prompt " + prompt.name() + " (" + prompt.type() + (prompt.multi() ? " multi" : "")
            + ") cannot fill parameter class " + c.getName());
      }
    }
    expect(params, ReportEngineParameters.P_USER_CLIENTS, Collection.class, problems);
    expect(params, ReportEngineParameters.P_IS_MINISTRY, Boolean.class, problems);
    expect(params, ReportEngineParameters.P_MAP_RENDERER, java.util.function.BiFunction.class, problems);
    for (String s : List.of(ReportEngineParameters.SUBREPORT_DIR, ReportEngineParameters.SUBREPORT_EXT,
        ReportEngineParameters.IMAGE_DIR, ReportEngineParameters.P_USER_ID, ReportEngineParameters.P_MAPVIEW_URL)) {
      expect(params, s, String.class, problems);
    }
    return problems;
  }

  private static boolean isScalar(Class<?> c) {
    return c == String.class || Number.class.isAssignableFrom(c) || c == Object.class;
  }

  private static void expect(Map<String, JRParameter> params, String name, Class<?> type, List<String> problems) {
    JRParameter p = params.get(name);
    if (p != null && !p.getValueClass().isAssignableFrom(type)) {
      problems.add("engine parameter " + name + " must be declared as " + type.getName()
          + " (or a supertype), not " + p.getValueClass().getName());
    }
  }

  /**
   * The hard rules for a compiled template (docs/reports.md): Java expressions, and a plain SQL
   * query, never a stored-procedure call. Empty when fine.
   */
  public static List<String> checkTemplate(String file, JasperReport report) {
    List<String> problems = new ArrayList<>();
    if (report.getLanguage() != null && !"java".equalsIgnoreCase(report.getLanguage())) {
      problems.add(file + ": language=\"" + report.getLanguage() + "\" (must be java)");
    }
    JRQuery q = report.getQuery();
    if (q != null && q.getText() != null && !q.getText().isBlank()) {
      String lang = q.getLanguage() == null ? "sql" : q.getLanguage().toLowerCase(Locale.ROOT);
      if (!lang.equals("sql")) problems.add(file + ": queryString language=\"" + q.getLanguage() + "\" (must be sql)");
      String text = q.getText().toLowerCase(Locale.ROOT);
      if (text.contains("{call") || text.contains("{ call") || text.matches("(?s)\\s*(begin|declare|call)\\b.*")) {
        problems.add(file + ": calls a stored procedure (rewrite it as plain SQL)");
      }
    }
    for (JRParameter p : report.getParameters()) {
      if (java.sql.ResultSet.class.isAssignableFrom(p.getValueClass())) {
        problems.add(file + ": parameter " + p.getName() + " is a ResultSet (a PL/SQL cursor)");
      }
    }
    return problems;
  }
}
