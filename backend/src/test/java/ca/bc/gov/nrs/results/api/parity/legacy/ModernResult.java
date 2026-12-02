package ca.bc.gov.nrs.results.api.parity.legacy;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.cfg.JsonNodeFeature;
import tools.jackson.databind.json.JsonMapper;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What a new service returned, flattened for comparison.
 *
 * @param scalars   dotted path → text ({@code milestones.phDeclaredInd}); arrays of scalars are joined with ", "
 * @param lists     path of an array of objects ({@code rows}, {@code units[].fspLinks} is not descended) →
 *                  its elements, each flattened the same way (nested object arrays inside an element are skipped)
 * @param errorKeys message keys of a {@link BusinessRuleException} (empty when the call succeeded)
 * @param exception text of any other exception, else null
 */
public record ModernResult(
    Map<String, String> scalars,
    Map<String, List<Map<String, String>>> lists,
    List<String> errorKeys,
    String exception) {

  // Jackson 3: java.time support is built in; exact BigDecimals = trailing zeroes kept.
  static final ObjectMapper MAPPER = JsonMapper.builder()
      .disable(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS)
      .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
      .disable(JsonNodeFeature.STRIP_TRAILING_BIGDECIMAL_ZEROES)
      .build();

  public ModernResult {
    scalars = scalars == null ? new LinkedHashMap<>() : scalars;
    lists = lists == null ? new LinkedHashMap<>() : lists;
    errorKeys = errorKeys == null ? List.of() : List.copyOf(errorKeys);
  }

  /** Flattens a service result (a record / bean / list) as the API would serialise it. */
  public static ModernResult of(Object dto) {
    Map<String, String> scalars = new LinkedHashMap<>();
    Map<String, List<Map<String, String>>> lists = new LinkedHashMap<>();
    JsonNode root = MAPPER.valueToTree(dto);
    if (root != null && root.isArray()) {
      lists.put("", elements(root));
    } else if (root != null) {
      walk(root, "", scalars, lists);
    }
    return new ModernResult(scalars, lists, List.of(), null);
  }

  /** The outcome of a call that threw. */
  public static ModernResult failed(Throwable t) {
    if (t instanceof BusinessRuleException b) {
      return new ModernResult(null, null, b.getViolations().stream().map(RuleViolation::key).toList(), null);
    }
    return new ModernResult(null, null, List.of(), t.getClass().getSimpleName() + ": " + t.getMessage());
  }

  public boolean failed() {
    return !errorKeys.isEmpty() || exception != null;
  }

  public List<Map<String, String>> list(String path) {
    return lists.getOrDefault(path, List.of());
  }

  private static void walk(JsonNode node, String prefix, Map<String, String> scalars,
      Map<String, List<Map<String, String>>> lists) {
    Iterator<Map.Entry<String, JsonNode>> fields = node.properties().iterator();
    while (fields.hasNext()) {
      Map.Entry<String, JsonNode> e = fields.next();
      String path = prefix.isEmpty() ? e.getKey() : prefix + "." + e.getKey();
      JsonNode v = e.getValue();
      if (v.isObject()) {
        walk(v, path, scalars, lists);
      } else if (v.isArray()) {
        if (allScalars(v)) {
          List<String> parts = new ArrayList<>();
          v.forEach(x -> parts.add(scalar(x)));
          scalars.put(path, String.join(", ", parts));
        } else {
          lists.put(path, elements(v));
        }
      } else {
        scalars.put(path, scalar(v));
      }
    }
  }

  private static List<Map<String, String>> elements(JsonNode array) {
    List<Map<String, String>> rows = new ArrayList<>();
    for (JsonNode el : array) {
      Map<String, String> row = new LinkedHashMap<>();
      if (el.isObject()) {
        walk(el, "", row, new LinkedHashMap<>());
      } else {
        row.put("value", scalar(el));
      }
      rows.add(row);
    }
    return rows;
  }

  private static boolean allScalars(JsonNode array) {
    for (JsonNode x : array) {
      if (x.isContainer()) return false;
    }
    return true;
  }

  private static String scalar(JsonNode v) {
    if (v == null || v.isNull() || v.isMissingNode()) return null;
    if (v.isBigDecimal()) return v.decimalValue().toPlainString();
    return v.asText();
  }
}
