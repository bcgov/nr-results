package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.search.client.ClientSearchRequest;
import ca.bc.gov.nrs.results.api.search.client.ClientSearchRow;
import ca.bc.gov.nrs.results.api.search.client.ClientSearchService;
import ca.bc.gov.nrs.results.api.struct.v1.PagedResult;
import ca.bc.gov.nrs.results.api.util.RequestUtil;
import java.util.List;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** SIL21 Client Search (menu screen and client lookup). Legacy action SIL21CLIENTSEARCH. */
@RestController
@RequestMapping(URL.BASE_URL)
@Tag(name = "Client search", description = "SIL21 Client Search")
public class ClientSearchController {

  private final ClientSearchService service;

  public ClientSearchController(ClientSearchService service) {
    this.service = service;
  }

  @PostMapping("/client-search")
  @PreAuthorize("@webade.can('SIL21CLIENTSEARCH')")
  @Operation(summary = "Search forest clients (one row per location); 50 per page")
  public PagedResult<ClientSearchRow> search(@RequestBody ClientSearchRequest request,
      @RequestParam(defaultValue = "0") int page) {
    return service.search(request, page);
  }

  /**
   * Type-ahead behind every client field (nr-fta's ClientComboBox): any RESULTS role, as the fields sit on
   * many screens with different entry actions. A licensee (BCeID, no org unit) only gets their own clients.
   */
  @GetMapping("/client-search/suggest")
  @PreAuthorize("hasAnyRole('RESULTS_VIEW_ONLY','RESULTS_PROJECT_VIEW','RESULTS_PROJECT_UPDATE')")
  @Operation(summary = "Client type-ahead: up to 20 client locations whose number or name contains q")
  public List<ClientSearchRow> suggest(@RequestParam(required = false) String q) {
    return service.suggest(q, RequestUtil.isMinistryUser() ? null : RequestUtil.getClientNumbers());
  }
}
