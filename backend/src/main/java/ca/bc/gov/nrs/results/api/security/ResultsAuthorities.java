package ca.bc.gov.nrs.results.api.security;

/**
 * {@code @PreAuthorize} expressions. {@link ResultsAuthoritiesConverter} grants
 * a user's highest main role <em>and every role below it</em>, so
 * {@code hasRole(X)} reads exactly like legacy {@code hasAuthority(X)}.
 *
 * <p>These are coarse gates only. The per-screen, per-button matrix (legacy
 * WebADE {@code ACTION_LNK}), opening ownership ({@code getOpeningSecurity})
 * and status locks are enforced by {@code ResultsAccessGuard} and the domain
 * services, failing closed. Reads stay open to any RESULTS role; legacy
 * scoped what licensees can see in the queries themselves.
 */
public final class ResultsAuthorities {

  private ResultsAuthorities() {}

  /** Any main RESULTS role (VIEW_ONLY and above). */
  public static final String ANY_MAIN_ROLE = "hasRole('RESULTS_VIEW_ONLY')";

  /**
   * The Reports page (catalog, prompt lists, runs): any main role, IDIR (ministry) users only. Legacy JCRS
   * reports did not scope rows to a licensee's clients, so licensees are refused here (user decision,
   * docs/reports.md "Security"); they keep RESULTS301's Opening Summary Report, which checks the opening.
   */
  public static final String MINISTRY_REPORTS =
      ANY_MAIN_ROLE + " and T(ca.bc.gov.nrs.results.api.util.RequestUtil).isIdirUser()";

  /** Reporting screens and report downloads. */
  public static final String REPORTING = "hasRole('RESULTS_REPORTING')";

  /** Data-entry writes (openings, activities, forest cover, attachments, submissions). */
  public static final String UPDATE = "hasRole('RESULTS_UPDATE')";

  /** Milestone declarations (regen delay, free growing). */
  public static final String DECLARATION = "hasRole('RESULTS_DECLARATION')";

  /** Inbox preview. */
  public static final String PREVIEW = "hasRole('RESULTS_PREVIEW')";

  /** Approvals (amendments, standards proposals, amalgamations, FRPA 108). */
  public static final String APPROVAL = "hasRole('RESULTS_APPROVAL')";

  /** System administration. */
  public static final String SYSTEM_ADMIN = "hasRole('RESULTS_SYSTEM_ADMIN')";

  /** Project screens, read. */
  public static final String PROJECT_VIEW =
      "hasAnyRole('RESULTS_PROJECT_VIEW','RESULTS_PROJECT_UPDATE')";

  /** Project screens, write. */
  public static final String PROJECT_UPDATE = "hasRole('RESULTS_PROJECT_UPDATE')";
}
