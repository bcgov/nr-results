package ca.bc.gov.nrs.results.api.report;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.sf.jasperreports.engine.JRParameter;
import net.sf.jasperreports.engine.JasperReport;

/**
 * Turns the prompt values of a run request into fill parameters (docs/reports.md "Prompts"):
 *
 * <ul>
 *   <li>only the report's declared prompts are taken; anything else in the request is ignored
 *       (legacy links carried extra URL parameters, e.g. RESULTS301's {@code p_dist_num});</li>
 *   <li>a missing or blank value takes the prompt's {@code default}; a required prompt still without
 *       one is refused with the legacy "{0} is required." message;</li>
 *   <li>each value is converted by prompt type to the class the JRXML declares for the parameter
 *       (a multi LIST to a {@code java.util.List} of its nested type);</li>
 *   <li>OPERATOR values must be one of the legacy {@code lov_operators}; static LIST values must be
 *       one of the listed ones.</li>
 * </ul>
 *
 * All problems are collected and thrown together as one {@link ReportPromptException} (400).
 */
final class ReportParameterConverter {

  static final String REQUIRED = "sil.error.usr.isrequired";
  static final String NOT_NUMBER = "sil.error.usr.numeric.float.type";
  static final String NOT_INTEGER = "sil.error.usr.numeric.int.type";
  static final String BAD_DATE = "sil.error.usr.date.format.general";
  static final String INVALID = "sil.error.usr.invalid.value";
  static final String DATE_FORMAT = "YYYY-MM-DD";

  private ReportParameterConverter() {}

  static Map<String, Object> convert(ReportDefinition def, JasperReport report, Map<String, ?> supplied) {
    Map<String, JRParameter> declared = new HashMap<>();
    if (report != null) {
      for (JRParameter p : report.getParameters()) declared.put(p.getName(), p);
    }
    Map<String, ?> in = supplied == null ? Map.of() : supplied;
    Map<String, Object> out = new HashMap<>();
    List<RuleViolation> problems = new ArrayList<>();
    for (ReportPrompt prompt : def.prompts()) {
      List<String> raw = values(in.get(prompt.name()));
      if (prompt.multi() && raw.size() == 1) raw = split(raw.get(0));
      if (raw.isEmpty() && prompt.defaultValue() != null && !prompt.defaultValue().isBlank()) {
        raw = prompt.multi() ? split(prompt.defaultValue()) : List.of(prompt.defaultValue().trim());
      }
      if (raw.isEmpty()) {
        if (prompt.required()) problems.add(RuleViolation.fieldError(prompt.name(), REQUIRED, prompt.label()));
        else out.put(prompt.name(), prompt.multi() ? List.of() : null);
        continue;
      }
      JRParameter param = declared.get(prompt.name());
      Class<?> target = param == null ? null : param.getValueClass();
      try {
        out.put(prompt.name(), convert(prompt, raw, param, target));
      } catch (PromptValueException ex) {
        problems.add(RuleViolation.fieldError(prompt.name(), ex.key, ex.args));
      }
    }
    if (!problems.isEmpty()) throw new ReportPromptException(problems);
    return out;
  }

  private static Object convert(ReportPrompt prompt, List<String> raw, JRParameter param, Class<?> target) {
    if (prompt.multi()) {
      Class<?> element = param == null || param.getNestedType() == null ? String.class : param.getNestedType();
      List<Object> list = new ArrayList<>();
      for (String v : raw) {
        checkListed(prompt, v);
        list.add(scalar(prompt, v, element));
      }
      return list;
    }
    if (raw.size() > 1) throw new PromptValueException(INVALID, prompt.label());
    String v = raw.get(0);
    if (prompt.type() == PromptType.LIST) checkListed(prompt, v);
    return scalar(prompt, v, target == null ? defaultClass(prompt.type()) : target);
  }

  private static Class<?> defaultClass(PromptType type) {
    return switch (type) {
      case DATE -> java.util.Date.class;
      case BOOLEAN -> String.class;
      case NUMBER -> BigDecimal.class;
      default -> String.class;
    };
  }

  private static void checkListed(ReportPrompt prompt, String value) {
    ReportPrompt.Options o = prompt.options();
    if (o != null && o.values() != null && !o.values().isEmpty()
        && o.values().stream().noneMatch(x -> x.value().equals(value))) {
      throw new PromptValueException(INVALID, prompt.label());
    }
  }

  static Object scalar(ReportPrompt prompt, String value, Class<?> target) {
    String label = prompt.label();
    return switch (prompt.type()) {
      case OPERATOR -> {
        if (!PromptType.isOperator(value)) throw new PromptValueException(INVALID, label);
        yield value;
      }
      case DATE -> date(label, value, target);
      case BOOLEAN -> bool(label, value, target);
      case NUMBER -> number(label, value, target, true);
      case TEXT, LIST -> Number.class.isAssignableFrom(target) ? number(label, value, target, false) : value;
    };
  }

  private static Object date(String label, String value, Class<?> target) {
    LocalDate d;
    try {
      d = LocalDate.parse(value.length() > 10 ? value.substring(0, 10) : value);
    } catch (DateTimeParseException ex) {
      throw new PromptValueException(BAD_DATE, label, DATE_FORMAT);
    }
    if (target == String.class) return d.toString();
    if (target == LocalDate.class) return d;
    if (target == LocalDateTime.class) return d.atStartOfDay();
    if (target == java.sql.Date.class) return java.sql.Date.valueOf(d);
    if (target == Timestamp.class) return Timestamp.valueOf(d.atStartOfDay());
    return java.util.Date.from(d.atStartOfDay(ZoneId.systemDefault()).toInstant());
  }

  private static Object bool(String label, String value, Class<?> target) {
    String v = value.trim().toUpperCase(java.util.Locale.ROOT);
    boolean yes;
    if (v.equals("Y") || v.equals("YES") || v.equals("TRUE")) yes = true;
    else if (v.equals("N") || v.equals("NO") || v.equals("FALSE")) yes = false;
    else throw new PromptValueException(INVALID, label);
    return target == Boolean.class ? Boolean.valueOf(yes) : (yes ? "Y" : "N");
  }

  private static Object number(String label, String value, Class<?> target, boolean keepText) {
    BigDecimal n;
    try {
      n = new BigDecimal(value.trim());
    } catch (NumberFormatException ex) {
      throw new PromptValueException(NOT_NUMBER, label);
    }
    try {
      if (target == Integer.class) return n.intValueExact();
      if (target == Long.class) return n.longValueExact();
      if (target == Short.class) return n.shortValueExact();
      if (target == BigInteger.class) return n.toBigIntegerExact();
    } catch (ArithmeticException ex) {
      throw new PromptValueException(NOT_INTEGER, label);
    }
    if (target == Double.class) return n.doubleValue();
    if (target == Float.class) return n.floatValue();
    if (target == BigDecimal.class || target == Number.class) return n;
    return keepText ? value.trim() : n;
  }

  /** A request value as a list of non-blank strings: a scalar, a JSON array, or a comma list. */
  static List<String> values(Object v) {
    if (v == null) return List.of();
    if (v instanceof Collection<?> c) {
      Set<String> out = new LinkedHashSet<>();
      for (Object o : c) {
        if (o != null && !o.toString().isBlank()) out.add(o.toString().trim());
      }
      return List.copyOf(out);
    }
    String s = v.toString().trim();
    return s.isEmpty() ? List.of() : List.of(s);
  }

  private static List<String> split(String commaList) {
    List<String> out = new ArrayList<>();
    for (String s : commaList.split(",")) {
      if (!s.isBlank()) out.add(s.trim());
    }
    return out;
  }

  /** One bad value: a legacy message key and its arguments. */
  static final class PromptValueException extends RuntimeException {
    final String key;
    final String[] args;

    PromptValueException(String key, String... args) {
      super(key, null, false, false);
      this.key = key;
      this.args = args;
    }
  }
}
