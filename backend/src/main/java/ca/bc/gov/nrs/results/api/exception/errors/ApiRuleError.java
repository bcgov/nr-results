package ca.bc.gov.nrs.results.api.exception.errors;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * A business-rule failure as returned to the SPA: the legacy message key (so
 * the UI and tests can match on it), its severity ({@code ERROR} / {@code WARNING}),
 * the request field it concerns (if any), and the resolved legacy message text.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiRuleError(String key, String severity, String field, String message)
    implements ApiSubError {

  @Override
  public String getField() {
    return field;
  }

  @Override
  public String getMessage() {
    return message;
  }

  @Override
  @JsonIgnore
  public String getObject() {
    return null;
  }

  @Override
  @JsonIgnore
  public Object getRejectedValue() {
    return null;
  }
}
