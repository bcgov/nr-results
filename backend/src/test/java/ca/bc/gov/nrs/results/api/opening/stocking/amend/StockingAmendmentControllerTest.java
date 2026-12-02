package ca.bc.gov.nrs.results.api.opening.stocking.amend;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.Declared;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.Screen;
import ca.bc.gov.nrs.results.api.opening.stocking.amend.Amd312Model.WriteResult;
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
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** RESULTS312 gates: the screen action for the read, each legacy button action for its write. */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "spring.messages.basename=messages/legacy,messages/results")
class StockingAmendmentControllerTest {

  private static final String BASE = "/api/v1/results/openings/42/stocking-amendment";

  @Autowired
  MockMvc mvc;

  @MockitoBean
  Amd312Service service;

  @MockitoBean
  UserContextService users;

  private static final UserContext USER = new UserContext("IDIR\\X", "RESULTS_UPDATE", true, 1L, "D", "", "");
  private static final WriteResult OK = new WriteResult(7L, false);

  @BeforeEach
  void setUp() {
    when(users.current()).thenReturn(USER);
    when(service.get(anyLong(), any(), any(), any())).thenReturn(new Screen(42L, "AMD", 5L, 3, "", "FTML", "N", "",
        "", List.of(), -1, Declared.NONE, "I", null, List.of(), List.of(), null, List.of()));
    when(service.saveSu(anyLong(), any(), any())).thenReturn(OK);
    when(service.saveSpecies(anyLong(), anyBoolean(), any(), any())).thenReturn(OK);
    when(service.discard(anyLong(), any(), any())).thenReturn(OK);
    when(service.convertLayers(anyLong(), any(), any())).thenReturn(OK);
  }

  private static RequestPostProcessor roles(String... r) {
    return jwt().jwt(j -> j.claim("client_roles", List.of(r)));
  }

  @Test
  void viewOnlyMayOpenTheScreen() throws Exception {
    mvc.perform(get(BASE).param("suId", "7").param("layer", "4").with(roles("RESULTS_VIEW_ONLY")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.amendmentNumber").value(3))
        .andExpect(jsonPath("$.layerCode").value("I"));
    verify(service).get(eq(42L), eq(7L), eq("4"), eq(USER));
  }

  @Test
  void reportingMayNotOpenIt() throws Exception {
    mvc.perform(get(BASE).with(roles("RESULTS_REPORTING"))).andExpect(status().isForbidden());
  }

  @Test
  void viewOnlyMayNotWrite() throws Exception {
    for (String path : List.of("/su", "/su/delete", "/rationale", "/layer", "/layer/delete", "/layer/convert-to-multi",
        "/layer/convert-to-single", "/layer/copy", "/species/preferred", "/species/acceptable",
        "/species/preferred/delete", "/species/acceptable/delete", "/discard")) {
      mvc.perform(post(BASE + path).with(roles("RESULTS_VIEW_ONLY")).contentType(MediaType.APPLICATION_JSON)
          .content("{}")).andExpect(status().isForbidden());
    }
    mvc.perform(get(BASE + "/regime-defaults/5").with(roles("RESULTS_VIEW_ONLY"))).andExpect(status().isForbidden());
  }

  @Test
  void updateRoleMayWrite() throws Exception {
    mvc.perform(post(BASE + "/su").with(roles("RESULTS_UPDATE")).contentType(MediaType.APPLICATION_JSON)
            .content("{\"standardsUnitId\":\"A\",\"bec\":{\"bgcZoneCode\":\"IDF\"}}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.stockingStandardUnitId").value(7));
    mvc.perform(post(BASE + "/species/acceptable").with(roles("RESULTS_DECLARATION"))
        .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isOk());
    verify(service).saveSpecies(eq(42L), eq(false), any(), eq(USER));
    mvc.perform(post(BASE + "/layer/convert-to-single").with(roles("RESULTS_APPROVAL"))
        .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isOk());
    mvc.perform(post(BASE + "/discard").with(roles("RESULTS_SYSTEM_ADMIN")).contentType(MediaType.APPLICATION_JSON)
        .content("{\"openingRevisionCount\":5}")).andExpect(status().isOk());
    verify(service).discard(eq(42L), any(), eq(USER));
  }

  @Test
  void ruleFailuresComeBackAs422WithTheLegacyText() throws Exception {
    when(service.saveSu(anyLong(), any(), any())).thenThrow(new BusinessRuleException(
        RuleViolation.error("results.web.usr.database.opening.status.changed")));
    mvc.perform(post(BASE + "/su").with(roles("RESULTS_UPDATE")).contentType(MediaType.APPLICATION_JSON).content("{}"))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.message")
            .value("The opening status has been modified by another user. Please reselect data."));
  }

  @Test
  void unauthenticatedIsRefused() throws Exception {
    mvc.perform(get(BASE)).andExpect(status().isUnauthorized());
    verify(service, org.mockito.Mockito.never()).get(anyLong(), isNull(), isNull(), any());
  }
}
