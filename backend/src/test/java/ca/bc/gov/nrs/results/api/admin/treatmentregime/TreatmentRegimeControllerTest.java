package ca.bc.gov.nrs.results.api.admin.treatmentregime;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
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
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** RESULTS530/531 gates: the legacy button action and the WebADE DB action of its package call. */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "spring.messages.basename=messages/legacy,messages/results")
class TreatmentRegimeControllerTest {

  @Autowired
  MockMvc mvc;

  @MockitoBean
  Trt530Service regimes;

  @MockitoBean
  Trt531Service details;

  @MockitoBean
  Trt531CopyService copies;

  @MockitoBean
  UserContextService users;

  private static final UserContext USER = new UserContext("IDIR\\X", "RESULTS_UPDATE", true, 10L, "D", "", "");
  private static final Trt530List LIST = new Trt530List(10L, List.of(), true);
  private static final Trt531Details DETAILS = new Trt531Details(5L, "R", 10L, "DCK", "IDF", "", "", "", "", "", "",
      1L, null, "", "", "", List.of(), true);

  @BeforeEach
  void setUp() {
    when(users.current()).thenReturn(USER);
    when(regimes.list(any(), any(), anyBoolean())).thenReturn(LIST);
    when(regimes.save(any(), any(), anyBoolean())).thenReturn(LIST);
    when(regimes.delete(anyLong(), any(), any(), anyBoolean())).thenReturn(10L);
    when(details.details(anyLong(), any(), any(), any(), anyBoolean())).thenReturn(DETAILS);
    when(details.recalculate(anyLong(), any(), any(), anyBoolean())).thenReturn(DETAILS);
    when(details.saveActivity(anyLong(), any(), any(), anyBoolean())).thenReturn(DETAILS);
    when(details.removeActivity(anyLong(), anyLong(), any(), any(), anyBoolean())).thenReturn(DETAILS);
    when(copies.copy(anyLong(), any(), any())).thenReturn(new Trt531Requests.CopyResult(42L, List.of(1L)));
  }

  private static RequestPostProcessor roles(String... r) {
    return jwt().jwt(j -> j.claim("client_roles", List.of(r)));
  }

  private org.springframework.test.web.servlet.ResultActions postJson(String url, String role) throws Exception {
    return mvc.perform(post(url).with(roles(role)).contentType(MediaType.APPLICATION_JSON).content("{}"));
  }

  @Test
  void viewOnlyMayListAndSeeDetailsButNotWrite() throws Exception {
    mvc.perform(get("/api/v1/results/treatment-regimes?orgUnitNo=10").with(roles("RESULTS_VIEW_ONLY")))
        .andExpect(status().isOk()).andExpect(jsonPath("$.canMaintain").value(true));
    mvc.perform(get("/api/v1/results/treatment-regimes/5").with(roles("RESULTS_VIEW_ONLY")))
        .andExpect(status().isOk()).andExpect(jsonPath("$.treatmentRegimeId").value(5));
    for (String url : List.of("/api/v1/results/treatment-regimes", "/api/v1/results/treatment-regimes/5/delete",
        "/api/v1/results/treatment-regimes/5/details-delete", "/api/v1/results/treatment-regimes/5/activities",
        "/api/v1/results/treatment-regimes/5/activities/7/delete", "/api/v1/results/treatment-regimes/5/recalculate",
        "/api/v1/results/openings/42/treatment-regime-copy")) {
      postJson(url, "RESULTS_VIEW_ONLY").andExpect(status().isForbidden());
    }
  }

  @Test
  void reportingHoldsTheDeleteButtonButNotTheRemoveDbAction() throws Exception {
    postJson("/api/v1/results/treatment-regimes/5/delete", "RESULTS_REPORTING").andExpect(status().isForbidden());
    postJson("/api/v1/results/treatment-regimes", "RESULTS_REPORTING").andExpect(status().isForbidden());
  }

  @Test
  void projectRolesMayNotEnter() throws Exception {
    mvc.perform(get("/api/v1/results/treatment-regimes?orgUnitNo=10").with(roles("RESULTS_PROJECT_UPDATE")))
        .andExpect(status().isForbidden());
  }

  @Test
  void updateRoleMayMaintainAndCopy() throws Exception {
    postJson("/api/v1/results/treatment-regimes", "RESULTS_UPDATE").andExpect(status().isOk());
    postJson("/api/v1/results/treatment-regimes/5/delete", "RESULTS_DECLARATION").andExpect(status().isOk());
    postJson("/api/v1/results/treatment-regimes/5/details-delete", "RESULTS_APPROVAL").andExpect(status().isOk());
    postJson("/api/v1/results/treatment-regimes/5/activities", "RESULTS_UPDATE").andExpect(status().isOk());
    postJson("/api/v1/results/treatment-regimes/5/activities/7/delete", "RESULTS_UPDATE")
        .andExpect(status().isOk());
    postJson("/api/v1/results/treatment-regimes/5/recalculate", "RESULTS_UPDATE").andExpect(status().isOk());
    postJson("/api/v1/results/openings/42/treatment-regime-copy", "RESULTS_SYSTEM_ADMIN")
        .andExpect(status().isOk()).andExpect(jsonPath("$.activityTreatmentUnitIds[0]").value(1));
    verify(regimes, times(2)).delete(eq(5L), any(), eq(USER), eq(false));
    verify(copies).copy(eq(42L), any(), eq(USER));
  }

  @Test
  void systemAdminIsPassedToTheService() throws Exception {
    postJson("/api/v1/results/treatment-regimes", "RESULTS_SYSTEM_ADMIN").andExpect(status().isOk());
    verify(regimes).save(any(), eq(USER), eq(true));
  }

  @Test
  void ruleFailuresComeBackAs422WithTheLegacyText() throws Exception {
    when(copies.copy(anyLong(), any(), any())).thenThrow(new BusinessRuleException(
        RuleViolation.error("results.web.error.usr.regime.date.error")));
    postJson("/api/v1/results/openings/42/treatment-regime-copy", "RESULTS_UPDATE")
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.subErrors[0].message")
            .value("Over-ride Activation Date is Mandatory if no Disturbance Dates exist for the opening."));
  }

  @Test
  void unauthenticatedIsRefused() throws Exception {
    mvc.perform(get("/api/v1/results/treatment-regimes")).andExpect(status().isUnauthorized());
  }
}
