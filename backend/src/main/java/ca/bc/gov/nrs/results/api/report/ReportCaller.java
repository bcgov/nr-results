package ca.bc.gov.nrs.results.api.report;

import ca.bc.gov.nrs.results.api.util.RequestUtil;
import java.util.List;

/**
 * Who runs a report, from the access token (never from the request body): the values the engine
 * passes as {@code P_USER_ID}, {@code P_USER_CLIENTS} and {@code P_IS_MINISTRY}.
 *
 * @param userId   {@code IDIR\JSMITH} / {@code BCEID\x} ({@link RequestUtil#getCurrentAuditUserId()})
 * @param clients  the caller's forest clients; empty for a ministry user
 * @param ministry legacy {@code isMinistryUser} ({@link RequestUtil#isMinistryUser()})
 */
public record ReportCaller(String userId, List<String> clients, boolean ministry) {

  public ReportCaller {
    userId = userId == null ? "" : userId;
    clients = clients == null ? List.of() : List.copyOf(clients);
  }

  public static ReportCaller current() {
    boolean ministry = RequestUtil.isMinistryUser();
    return new ReportCaller(RequestUtil.getCurrentAuditUserId(),
        ministry ? List.of() : RequestUtil.getClientNumbers(), ministry);
  }
}
