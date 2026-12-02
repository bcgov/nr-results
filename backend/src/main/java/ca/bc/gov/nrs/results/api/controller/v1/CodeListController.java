package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.codes.CodeEntry;
import ca.bc.gov.nrs.results.api.codes.CodeListService;
import ca.bc.gov.nrs.results.api.constants.v1.URL;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Set;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Legacy code lists for dropdowns. Lists are keyed by their legacy lookup code
 * (WEB-INF/packagemap.xml) so each ported screen can name exactly the list its
 * legacy JSP used. Open to every RESULTS user, as legacy POPULATE_FORM was.
 */
@RestController
@RequestMapping(URL.BASE_URL)
@Tag(name = "Code lists", description = "Legacy code lists (dropdowns)")
public class CodeListController {

  private final CodeListService codes;

  public CodeListController(CodeListService codes) {
    this.codes = codes;
  }

  @GetMapping(URL.CODE_LISTS)
  @Operation(summary = "Available lookup codes")
  public Set<String> lookupCodes() {
    return codes.lookupCodes();
  }

  @GetMapping(URL.CODE_LIST)
  @Operation(summary = "One code list; filter is the legacy filter argument where the list takes one")
  public List<CodeEntry> list(@PathVariable String lookupCode, @RequestParam(required = false) String filter) {
    return filter == null ? codes.list(lookupCode) : codes.list(lookupCode, filter);
  }
}
