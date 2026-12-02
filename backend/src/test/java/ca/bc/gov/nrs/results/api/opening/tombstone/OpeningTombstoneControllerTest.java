package ca.bc.gov.nrs.results.api.opening.tombstone;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** The tombstone accepts the entry action of any opening tab (legacy WebADE grants). */
@SpringBootTest
@AutoConfigureMockMvc
// The test application.properties replaces the main one, which names the legacy bundles.
@TestPropertySource(properties = "spring.messages.basename=messages/legacy,messages/results")
class OpeningTombstoneControllerTest {

  @Autowired
  MockMvc mvc;

  @MockitoBean
  TombstoneService service;

  @MockitoBean
  UserContextService users;

  private static final Tombstone T = new Tombstone(TombstoneKeys.ofOpeningId(42L), "APP", "Approved", "ACME",
      "12.5", "10.0", "9.0", "0.0", "12.5", "FTML", 3L, true, false);

  @BeforeEach
  void setUp() {
    when(users.current()).thenReturn(new UserContext("IDIR\\X", "RESULTS_VIEW_ONLY", true, 1L, "D", "", ""));
    when(service.get(anyLong(), any())).thenReturn(T);
    when(service.search(any(), any())).thenReturn(T);
  }

  private static org.springframework.test.web.servlet.request.RequestPostProcessor roles(String... r) {
    return jwt().jwt(j -> j.claim("client_roles", List.of(r)));
  }

  @Test
  void viewOnlyMayLoadATombstone() throws Exception {
    mvc.perform(get("/api/v1/results/openings/42/tombstone").with(roles("RESULTS_VIEW_ONLY")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.keys.openingId").value("42"))
        .andExpect(jsonPath("$.editEnabled").value(true))
        .andExpect(jsonPath("$.canUpdate").value(false));
  }

  @Test
  void projectViewMayLoadItForTheProjectsTab() throws Exception {
    mvc.perform(get("/api/v1/results/openings/42/tombstone").with(roles("RESULTS_PROJECT_VIEW")))
        .andExpect(status().isOk());
  }

  @Test
  void previewAloneMayNot() throws Exception {
    mvc.perform(get("/api/v1/results/openings/42/tombstone").with(roles("RESULTS_PREVIEW")))
        .andExpect(status().isForbidden());
    mvc.perform(post("/api/v1/results/openings/tombstone-search").with(roles("RESULTS_PREVIEW"))
            .contentType(MediaType.APPLICATION_JSON).content("{}"))
        .andExpect(status().isForbidden());
  }

  @Test
  void unauthenticatedIsRefused() throws Exception {
    mvc.perform(get("/api/v1/results/openings/42/tombstone")).andExpect(status().isUnauthorized());
  }

  @Test
  void searchReturnsTheLegacyMessagesAs422() throws Exception {
    when(service.search(any(), any())).thenThrow(new BusinessRuleException(
        RuleViolation.error("results.web.usr.database.no.records.found", "Opening ID", " Licence Number")));
    mvc.perform(post("/api/v1/results/openings/tombstone-search").with(roles("RESULTS_UPDATE"))
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"criteria\":{\"openingId\":\"9\"},\"current\":null}"))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.message").value("Opening ID not found in RESULTS."))
        .andExpect(jsonPath("$.subErrors[0].key").value("results.web.usr.database.no.records.found"));
  }
}
