package ca.bc.gov.nrs.results.api.constants.v1;

/** API path constants. One class per API version; every path sits under {@link #BASE_URL}. */
public final class URL {

  private URL() {}

  public static final String BASE_URL = "/api/v1/results";

  /** The caller's RESULTS user context (roles, ministry/licensee, org unit, client). */
  public static final String ME = "/me";

  /** A forest client's display name. */
  public static final String CLIENT_NAME = "/clients/{clientNumber}/name";
}
