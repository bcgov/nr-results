package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.search.damageagent.DamageAgentSearchRequest;
import ca.bc.gov.nrs.results.api.search.damageagent.DamageAgentSearchRow;
import ca.bc.gov.nrs.results.api.search.damageagent.DamageAgentSearchService;
import ca.bc.gov.nrs.results.api.struct.v1.PagedResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * RESULTS125 Damage Agent Search (menu only). The header form posts
 * submitAction, so legacy checked only the base action
 * RESULTS125DAMAGEAGENTSRCHACTION (docs/legacy/screens.md 0.7).
 */
@RestController
@RequestMapping(URL.BASE_URL)
@Tag(name = "Damage agent search", description = "RESULTS125 Damage Agent Search")
public class DamageAgentSearchController {

  private final DamageAgentSearchService service;

  public DamageAgentSearchController(DamageAgentSearchService service) {
    this.service = service;
  }

  @PostMapping("/damage-agent-search")
  @PreAuthorize("@webade.can('RESULTS125DAMAGEAGENTSRCHACTION')")
  @Operation(summary = "Search damage agents by code prefix and name; 50 per page")
  public PagedResult<DamageAgentSearchRow> search(@RequestBody DamageAgentSearchRequest request,
      @RequestParam(defaultValue = "0") int page) {
    return service.search(request, page);
  }
}
