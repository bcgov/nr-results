package ca.bc.gov.nrs.results.api.xml;

import java.io.InputStream;
import java.time.Instant;
import java.util.List;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

/**
 * Read side: list, detail with outcome, original file. ESF had these screens; legacy RESULTS had no WebADE action
 * for them, so the endpoint gate is the data-entry role (RESULTS_UPDATE and above, as {@code /submission/xml} in the
 * menu), and rows are limited to the caller's own submissions unless the caller is a ministry administrator
 * ({@link XmlSecurity#isAdmin}: RESULTS_SYSTEM_ADMIN without a client scope).
 */
@Service
public class XmlSubmissionQueryService {

  private final XmlSubmissionStore store;
  private final XmlSecurity security;
  private final XmlHelpUrlProcessor helpUrls;

  public XmlSubmissionQueryService(XmlSubmissionStore store, XmlSecurity security, XmlHelpUrlProcessor helpUrls) {
    this.store = store;
    this.security = security;
    this.helpUrls = helpUrls;
  }

  /** Filters: status code, submitted from/to (inclusive, either may be null). */
  public XmlSubmissionViews.ListView list(String status, Instant from, Instant to,
      XmlSubmissionUploadService.Submitter who) {
    boolean admin = security.isAdmin(who.grants());
    List<XmlSubmissionViews.Summary> rows = store.index().stream()
        .filter(s -> admin || who.submittedBy().equalsIgnoreCase(s.submittedBy()))
        .filter(s -> status == null || status.isBlank() || s.status().name().equalsIgnoreCase(status.trim()))
        .filter(s -> from == null || (s.submittedAt() != null && !s.submittedAt().isBefore(from)))
        .filter(s -> to == null || (s.submittedAt() != null && !s.submittedAt().isAfter(to)))
        .map(XmlSubmissionViews.Summary::of)
        .toList();
    return new XmlSubmissionViews.ListView(rows, admin);
  }

  public XmlSubmissionViews.Detail detail(long id, XmlSubmissionUploadService.Submitter who) {
    XmlSubmissionRecord r = visible(id, who);
    return new XmlSubmissionViews.Detail(XmlSubmissionViews.Summary.of(r), store.outcome(id).orElse(null),
        helpUrls.baseUrl());
  }

  /** The original file and its name. */
  public record Download(String fileName, InputStream content) {}

  public Download original(long id, XmlSubmissionUploadService.Submitter who) {
    XmlSubmissionRecord r = visible(id, who);
    return new Download(r.fileName(), store.openOriginal(id));
  }

  private XmlSubmissionRecord visible(long id, XmlSubmissionUploadService.Submitter who) {
    XmlSubmissionRecord r = store.record(id)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Submission " + id + " was not found."));
    if (!security.isAdmin(who.grants()) && !who.submittedBy().equalsIgnoreCase(r.submittedBy())) {
      throw new AccessDeniedException("Not your submission");
    }
    return r;
  }
}
