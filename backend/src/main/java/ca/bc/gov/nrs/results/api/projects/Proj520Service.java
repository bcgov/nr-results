package ca.bc.gov.nrs.results.api.projects;

import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.struct.v1.PagedResult;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import ca.bc.gov.nrs.results.api.validation.ClientField;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.context.MessageSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS520 Projects Search ({@code Results520ProjectsSearchAction.handleGet}, {@code ProjectSearchValidationManager},
 * {@code RESULTS_520_PROJECT_SEARCH.get}; docs/legacy/screens.md "P520"). Usable as the menu screen and as the
 * project lookup (legacy sub-search from RESULTS317 / RESULTS105 / RESULTS525).
 */
@Service
public class Proj520Service {

  /** Legacy {@code ProjectBean.PROJECT_STATUS_CODE_PLANNING}. */
  static final String PLANNED = "PLN";
  /** A full project id ({@code searchProjectId.length() == 13}) shows the "ignored" warning. */
  static final int FULL_ID_LENGTH = 13;

  private final SilvProjectListDao dao;
  private final NamedParameterJdbcTemplate jdbc;
  private final MessageSource messages;

  public Proj520Service(SilvProjectListDao dao, NamedParameterJdbcTemplate jdbc, MessageSource messages) {
    this.dao = dao;
    this.jdbc = jdbc;
    this.messages = messages;
  }

  /**
   * {@code Results520ProjectsSearchForm.setDefaults} (applied on Clear and when entered as a lookup; the first menu
   * entry started blank because the call in initValidators was commented out): the org unit of a district-level
   * user ({@code getDefaultOrgUnit}) and status Planned.
   */
  public Proj520Defaults defaults(UserContext user) {
    String org = "D".equals(user.orgLevel()) && user.orgUnitNo() != null ? user.orgUnitNo().toString() : "";
    return new Proj520Defaults(org, PLANNED);
  }

  /**
   * Search: the client field resolves what was typed, the validators run, then the query. Every row on one page
   * (legacy had no paging); "No records found." and the full-id warning as legacy messages.
   */
  @Transactional(readOnly = true)
  public PagedResult<SilvProjectRow> search(Proj520Request request) {
    Proj520Request r = request.withClient(ClientField.resolve(jdbc, request.clientNumber()));
    Proj520Rules.validate(r).throwIfAny();
    List<SilvProjectRow> rows = dao.search(Proj520Query.build(r));
    List<UiMessage> msgs = new ArrayList<>();
    if (r.searchProjectId().length() == FULL_ID_LENGTH) {
      msgs.add(UiMessage.info(text("results.web.warning.projectSearch.ignoreOtherCriteria",
          "Full Project Id has been provided. All other search criteria will be ignored.")));
    }
    if (rows.isEmpty()) msgs.add(UiMessage.info(text("results.web.error.usr.noRecord", "No records found.")));
    return new PagedResult<>(rows, 0, Math.max(1, rows.size()), rows.size(), msgs);
  }

  private String text(String key, String fallback) {
    return messages.getMessage(key, null, fallback, Locale.CANADA);
  }
}
