package ca.bc.gov.nrs.results.api.notification;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * The legacy e-mail templates ({@code classpath:mail/<name>.txt}, copied verbatim from nr-results
 * {@code webapp/templates/} and {@code src/main/resources/}) and their legacy rendering.
 * Spec: docs/legacy/business-rules-java.md "I1. Email", docs/legacy/screens.md "E-mail notifications",
 * docs/notifications.md.
 *
 * <ul>
 *   <li>Reading: line by line, each line followed by {@code \n} (legacy {@code TemplateReaderFileSystem}:
 *   CRLF becomes LF and the last line always ends with {@code \n}).</li>
 *   <li>Online templates ({@code web/frame/Template.getTemplateText}): subject = the text between the
 *   first {@code Subject:} and the next {@code \n} (verbatim, so {@code standardsProposalEmail} keeps its
 *   leading space); body = everything after the first {@code Body:}.</li>
 *   <li>Batch templates ({@code batch/EmailByDistrict}): no Subject/Body markers; the whole file is the
 *   body and the subject was hard-coded in Java ({@link #BATCH_SUBJECTS}).</li>
 *   <li>Placeholders ({@code Template.templateReplace}): {@code ${NAME}} replaced literally, every
 *   occurrence, body only (the subject was never substituted); unknown placeholders stay as they are.</li>
 * </ul>
 */
@Component
public class MailTemplates {

  /** Subjects {@code batch/EmailByDistrict} hard-coded for the two batch templates. */
  static final Map<String, String> BATCH_SUBJECTS = Map.of(
      "resultsEmailTemplate", "Results Notification of Overdue Inbox Items",
      "batchDistrictAmendSubmitEmail", "Opening Amendment Submission");

  private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([^}]*)}");

  /** One parsed template. */
  public record MailTemplate(String name, String subject, String body) {}

  /** A rendered message. */
  public record RenderedMail(String subject, String body) {}

  private final Map<String, Optional<MailTemplate>> cache = new ConcurrentHashMap<>();

  /** The template by legacy base name ({@code hqOpeningRemovalEmail}; a {@code .txt} suffix is accepted). */
  public Optional<MailTemplate> find(String name) {
    if (name == null || name.isBlank()) return Optional.empty();
    String base = baseName(name);
    return cache.computeIfAbsent(base, MailTemplates::load);
  }

  /**
   * Renders the template: legacy {@code EmailNotification.sendEmail} first replaced {@code ${TO_EMAIL}}
   * and {@code ${TO_RECIPIENT}}, then the caller's keys. Here this is a single pass over the template,
   * so a value that itself contains {@code ${...}} is not substituted again (legacy re-scanned from the
   * start and looped forever if a value contained its own placeholder).
   *
   * @param values placeholder values keyed by legacy name, with or without {@code ${...}}
   */
  public RenderedMail render(MailTemplate t, Map<String, String> values) {
    Map<String, String> byName = new java.util.HashMap<>();
    if (values != null) {
      values.forEach((k, v) -> byName.put(stripBraces(k), v == null ? "" : v));
    }
    Matcher m = PLACEHOLDER.matcher(t.body());
    StringBuilder out = new StringBuilder();
    while (m.find()) {
      String v = byName.get(m.group(1));
      m.appendReplacement(out, Matcher.quoteReplacement(v == null ? m.group() : v));
    }
    m.appendTail(out);
    return new RenderedMail(t.subject(), out.toString());
  }

  static String baseName(String name) {
    String n = name.trim();
    int slash = n.lastIndexOf('/');
    if (slash >= 0) n = n.substring(slash + 1);
    return n.endsWith(".txt") ? n.substring(0, n.length() - 4) : n;
  }

  static String stripBraces(String key) {
    if (key == null) return "";
    return key.startsWith("${") && key.endsWith("}") ? key.substring(2, key.length() - 1) : key;
  }

  private static Optional<MailTemplate> load(String base) {
    if (!base.matches("[A-Za-z0-9_-]+")) return Optional.empty();
    try (InputStream in = MailTemplates.class.getResourceAsStream("/mail/" + base + ".txt")) {
      if (in == null) return Optional.empty();
      return Optional.of(parse(base, read(in)));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  static String read(InputStream in) throws IOException {
    StringBuilder text = new StringBuilder();
    BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
    String line;
    while ((line = r.readLine()) != null) {
      text.append(line).append('\n');
    }
    return text.toString();
  }

  static MailTemplate parse(String base, String text) {
    String batchSubject = BATCH_SUBJECTS.get(base);
    if (batchSubject != null) return new MailTemplate(base, batchSubject, text);
    return new MailTemplate(base, between(text, "Subject:", "\n"), after(text, "Body:"));
  }

  /** commons-lang {@code StringUtils.substringBetween}; "" where legacy got null. */
  private static String between(String s, String open, String close) {
    int start = s.indexOf(open);
    if (start < 0) return "";
    int end = s.indexOf(close, start + open.length());
    return end < 0 ? "" : s.substring(start + open.length(), end);
  }

  /** commons-lang {@code StringUtils.substringAfter}. */
  private static String after(String s, String separator) {
    int pos = s.indexOf(separator);
    return pos < 0 ? "" : s.substring(pos + separator.length());
  }
}
