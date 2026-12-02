package ca.bc.gov.nrs.results.api.opening.landstatus;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** RESULTS330LANDSTATUSACTION: VIEW, RPT, UPD, DECL, APPR, ADMIN (docs/legacy/screens.md matrix). */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "spring.messages.basename=messages/legacy,messages/results")
class OpeningLandStatusControllerTest {

  private static final String PATH = "/api/v1/results/openings/42/land-status";

  @Autowired
  MockMvc mvc;

  @MockitoBean
  LandStatusService service;

  @MockitoBean
  UserContextService users;

  @BeforeEach
  void setUp() {
    when(users.current()).thenReturn(new UserContext("IDIR\\X", "RESULTS_VIEW_ONLY", true, 1L, "D", "", ""));
    when(service.get(anyLong(), any())).thenReturn(new LandStatusScreen("Yes", "No", "No", List.of(
        new LandStatusScreen.Row("2022-05-06", "1.0", "2.0", "3.0", "6.0", "4.0", "5.0", "6.0", "15.0", "7.0",
            "8.0", "15.0", "9.0", "10.0", "19.0", "11.0", "55.0"))));
  }

  private static RequestPostProcessor roles(String... r) {
    return jwt().jwt(j -> j.claim("client_roles", List.of(r)));
  }

  @ParameterizedTest
  @ValueSource(strings = {"RESULTS_VIEW_ONLY", "RESULTS_REPORTING", "RESULTS_UPDATE", "RESULTS_DECLARATION",
      "RESULTS_APPROVAL", "RESULTS_SYSTEM_ADMIN"})
  void theSixOpeningRolesMayView(String role) throws Exception {
    mvc.perform(get(PATH).with(roles(role)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.postHarvestInd").value("Yes"))
        .andExpect(jsonPath("$.rows[0].openingLandStatusDate").value("2022-05-06"))
        .andExpect(jsonPath("$.rows[0].grandTotal").value("55.0"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"RESULTS_PREVIEW", "RESULTS_PROJECT_UPDATE", "RESULTS_PROJECT_VIEW"})
  void otherRolesMayNot(String role) throws Exception {
    mvc.perform(get(PATH).with(roles(role))).andExpect(status().isForbidden());
  }

  @Test
  void unauthenticatedIsRefused() throws Exception {
    mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
  }

  @Test
  void tombstoneRefusalIs422WithTheLegacyText() throws Exception {
    when(service.get(anyLong(), any())).thenThrow(
        new BusinessRuleException(RuleViolation.error("results.error.opening.licensee")));
    mvc.perform(get(PATH).with(roles("RESULTS_UPDATE")))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.subErrors[0].key").value("results.error.opening.licensee"));
  }
}
