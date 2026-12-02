package ca.bc.gov.nrs.results.api.report;

/**
 * Prompt (legacy JCRS input control) types, and the Java value each becomes when the report is
 * filled (docs/reports.md "Prompts"). The JRXML parameter's declared class decides the exact
 * type: {@link ReportParameterConverter} converts to it.
 */
public enum PromptType {
  /** Free text (JCRS Text_Input_type). Blank is null. */
  TEXT,
  /** A number (JCRS Number_Input_Type): Integer, Long, BigDecimal, Double... or its text. */
  NUMBER,
  /** A date typed or picked as {@code YYYY-MM-DD} (JCRS Date_Input_Type): {@code java.util.Date} by default. */
  DATE,
  /** A Y/N flag: {@code Boolean} for a Boolean parameter, otherwise "Y" / "N". */
  BOOLEAN,
  /** A pick list (JCRS single/multi-select query or static list); multi becomes a {@code java.util.Collection}. */
  LIST,
  /**
   * A comparison operator from the fixed legacy list {@code lov_operators}: one of {@link #OPERATORS},
   * passed as a plain String. The only prompt a JRXML may paste into its SQL with {@code $P!{}}.
   */
  OPERATOR;

  /** Legacy JCRS {@code lov_operators}, in its order: value, label. */
  public static final java.util.List<PromptOption> OPERATORS = java.util.List.of(
      new PromptOption(">", "Greater Than"),
      new PromptOption(">=", "Greater Than Or Equal"),
      new PromptOption("=", "Equal"),
      new PromptOption("<=", "Less Than Or Equal"),
      new PromptOption("<", "Less Than"));

  public static boolean isOperator(String value) {
    return value != null && OPERATORS.stream().anyMatch(o -> o.value().equals(value));
  }
}
