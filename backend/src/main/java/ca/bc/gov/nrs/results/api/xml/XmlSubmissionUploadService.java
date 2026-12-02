package ca.bc.gov.nrs.results.api.xml;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.security.FamRoles;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import ca.bc.gov.nrs.results.api.upload.ScannedUpload;
import ca.bc.gov.nrs.results.api.upload.UploadGuard;
import ca.bc.gov.nrs.results.api.upload.UploadPolicy;
import ca.bc.gov.nrs.results.api.util.RequestUtil;
import java.io.IOException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.multipart.MultipartFile;
import org.xml.sax.SAXException;

/**
 * The upload (ESF's web front end and the agent's pre-parse steps; docs/legacy/esf-submissions.md §1, §2.6, §3.1,
 * §12.3, §12.4):
 * <ol>
 *   <li>{@link UploadGuard}: not empty, at most 100 MB (register U1), virus scan;</li>
 *   <li>XSD validation ({@link XmlSchemaValidator}): every problem with its line, nothing stored on failure;</li>
 *   <li>schema name/version ({@code ResultsAgent.checkSchemas}): the content must be a RESULTS submission and the
 *       bundled {@code mof-results.xsd} version must be accepted ({@code results.xml.schema-versions});</li>
 *   <li>pre-parse role check (§12.3) and client resolution (§12.4, register S1: a client the user does not hold is
 *       refused);</li>
 *   <li>id allocation ({@link XmlSubmissionIdAllocator}), then the file, the record (SUB) and the index row;</li>
 *   <li>queued for processing ({@link XmlSubmissionDispatcher}).</li>
 * </ol>
 * Validation-only: the file's {@code validationIndicator}, or the screen's checkbox.
 */
@Service
public class XmlSubmissionUploadService {

  /** Register U1: 100 MB. */
  public static final UploadPolicy POLICY = new UploadPolicy("xml-submission", 100L * 1024 * 1024);

  private final UploadGuard guard;
  private final XmlSchemaValidator schema;
  private final XmlDocumentParser parser;
  private final XmlSecurity security;
  private final XmlSubmissionIdAllocator ids;
  private final XmlSubmissionStore store;
  private final XmlSubmissionDispatcher dispatcher;
  private final UserContextService users;
  private final List<String> acceptedVersions;
  private final Clock clock;

  @Autowired
  public XmlSubmissionUploadService(UploadGuard guard, XmlSchemaValidator schema, XmlDocumentParser parser,
      XmlSecurity security, XmlSubmissionIdAllocator ids, XmlSubmissionStore store,
      XmlSubmissionDispatcher dispatcher, UserContextService users,
      @Value("${results.xml.schema-versions:5}") String acceptedVersions) {
    this(guard, schema, parser, security, ids, store, dispatcher, users, acceptedVersions, Clock.systemUTC());
  }

  XmlSubmissionUploadService(UploadGuard guard, XmlSchemaValidator schema, XmlDocumentParser parser,
      XmlSecurity security, XmlSubmissionIdAllocator ids, XmlSubmissionStore store,
      XmlSubmissionDispatcher dispatcher, UserContextService users, String acceptedVersions, Clock clock) {
    this.guard = guard;
    this.schema = schema;
    this.parser = parser;
    this.security = security;
    this.ids = ids;
    this.store = store;
    this.dispatcher = dispatcher;
    this.users = users;
    this.acceptedVersions = Arrays.stream(acceptedVersions.split(",")).map(String::trim).toList();
    this.clock = clock;
  }

  /** The caller's identity, captured for processing without a request (§12.1). */
  public record Submitter(String submittedBy, String name, String email, boolean idir, List<XmlGrant> grants,
      UserContext user) {}

  /** The current caller. */
  public Submitter currentSubmitter() {
    List<XmlGrant> grants = new ArrayList<>();
    Map<String, Object> claims = Map.of();
    try {
      claims = RequestUtil.getCurrentJwt().getClaims();
      for (String role : FamRoles.fromJwt(RequestUtil.getCurrentJwt())) {
        XmlGrant g = XmlGrant.of(role);
        if (g != null) grants.add(g);
      }
    } catch (RuntimeException e) {
      // no token: no grants
    }
    String display = text(claims.get("display_name"));
    if (display.isBlank()) display = text(claims.get("name"));
    return new Submitter(RequestUtil.getCurrentAuditUserId().toUpperCase(Locale.ROOT), display,
        text(claims.get("email")), RequestUtil.isIdirUser(), List.copyOf(grants), users.current());
  }

  public XmlSubmissionRecord upload(MultipartFile file, boolean validationOnlyRequested, Submitter who) {
    ScannedUpload up = guard.check(file, POLICY);

    List<XmlSchemaValidator.Problem> problems = schema.validate(up.content());
    if (!problems.isEmpty()) {
      List<RuleViolation> v = problems.stream()
          .map(p -> RuleViolation.fieldError("file", "results.xml.schema.error", p.text())).toList();
      throw new BusinessRuleException(v);
    }
    XmlSubmissionDocument doc;
    try {
      doc = new XmlSubmissionDocument(parser.parse(up.content()));
    } catch (SAXException | IOException e) {
      throw new BusinessRuleException(RuleViolation.fieldError("file", "results.xml.agent.error-parse"));
    }
    if (!doc.isResultsSubmission()) {
      throw new BusinessRuleException(RuleViolation.fieldError("file", "results.xml.agent.error-schema-name"));
    }
    if (!acceptedVersions.contains(XmlSchemaValidator.RESULTS_SCHEMA_VERSION)) {
      throw new BusinessRuleException(RuleViolation.fieldError("file", "results.xml.agent.error-schema-version"));
    }
    if (!security.preParse(who.grants())) {
      throw new BusinessRuleException(RuleViolation.error("results.xml.agent.error-security-roles"));
    }
    XmlSecurity.Client client = security.resolveClient(who.grants(), doc.clientCode(), doc.clientLocationCode());
    if (client.rejected()) {
      throw new BusinessRuleException(RuleViolation.error("results.xml.upload.client",
          Objects.toString(doc.clientCode(), ""), String.join(", ", client.userClients())));
    }

    long id;
    try {
      id = ids.allocate();
    } catch (XmlLocks.LockBusyException e) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
          "Submissions are busy right now; please try again in a minute.");
    }
    UserContext u = who.user();
    XmlSubmissionRecord rec = new XmlSubmissionRecord(id, XmlSubmissionStatus.SUB,
        validationOnlyRequested || doc.validationIndicator(), who.submittedBy(), who.name(), who.email(),
        doc.esfEmailAddress(), who.idir(), who.grants(), u == null ? null : u.effectiveRole(),
        u != null && u.ministry(), u == null ? null : u.orgUnitNo(), u == null ? "" : u.orgLevel(),
        client.clientNumber(), client.locnCode(), doc.districtCode(), doc.clientCode(), up.fileName(), up.size(),
        doc.openings().size(), clock.instant(), null, null, 0, null, null);
    store.putOriginal(id, up.content(), up.fileName());
    store.save(rec);
    dispatcher.submit(id);
    return rec;
  }

  private static String text(Object o) {
    return o == null ? "" : o.toString().trim();
  }
}
