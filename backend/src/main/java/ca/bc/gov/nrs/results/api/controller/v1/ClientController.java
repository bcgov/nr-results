package ca.bc.gov.nrs.results.api.controller.v1;

import ca.bc.gov.nrs.results.api.constants.v1.URL;
import ca.bc.gov.nrs.results.api.dao.ClientDao;
import ca.bc.gov.nrs.results.api.exception.EntityNotFoundException;
import ca.bc.gov.nrs.results.api.struct.v1.ClientNameResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Forest client lookups. */
@RestController
@RequestMapping(URL.BASE_URL)
@Tag(name = "Clients", description = "Forest client lookups")
public class ClientController {

  private final ClientDao clientDao;

  public ClientController(ClientDao clientDao) {
    this.clientDao = clientDao;
  }

  @GetMapping(URL.CLIENT_NAME)
  @Operation(summary = "A forest client's display name (legacy SIL_GET_CLIENT_NAME)")
  public ClientNameResponse clientName(@PathVariable String clientNumber) {
    if (!clientNumber.matches("\\d{8}")) {
      throw new IllegalArgumentException("Client number must be 8 digits.");
    }
    String name = clientDao.clientName(clientNumber);
    if (name == null) throw new EntityNotFoundException(ClientNameResponse.class, "clientNumber", clientNumber);
    return new ClientNameResponse(clientNumber, name);
  }
}
