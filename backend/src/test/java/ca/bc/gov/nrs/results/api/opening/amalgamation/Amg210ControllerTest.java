package ca.bc.gov.nrs.results.api.opening.amalgamation;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.inbox.approval.ApprovalOutcome;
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

/** RESULTS210 endpoints, each gated by its legacy WebADE action (webade-action-grants.csv). */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "spring.messages.basename=messages/legacy,messages/results")
class Amg210ControllerTest {

  private static final String BASE = "/api/v1/results/amalgamations/55";

  @Autowired
  MockMvc mvc;

  @MockitoBean
  Amg210Service service;

  @MockitoBean
  UserContextService users;

  @BeforeEach
  void setUp() {
    when(users.current()).thenReturn(new UserContext("IDIR\\X", "RESULTS_APPROVAL", true, 1817L, "D", "", ""));
    when(service.approve(anyLong(), any())).thenReturn(new ApprovalOutcome(List.of(
        new RuleViolation("results.web.warning.amalgamation.approval.success", List.of(),
            RuleViolation.Severity.MESSAGE, null))));
    when(service.reject(anyLong(), any(), any())).thenReturn(ApprovalOutcome.none());
  }

  private static RequestPostProcessor roles(String... r) {
    return jwt().jwt(j -> j.claim("client_roles", List.of(r)));
  }

  @Test
  void viewFollowsTheEntryGrant() throws Exception {
    for (String role : List.of("RESULTS_VIEW_ONLY", "RESULTS_UPDATE", "RESULTS_DECLARATION", "RESULTS_APPROVAL",
        "RESULTS_SYSTEM_ADMIN")) {
      mvc.perform(get(BASE).with(roles(role))).andExpect(status().isOk());
    }
    for (String role : List.of("RESULTS_PREVIEW", "RESULTS_REPORTING", "RESULTS_PROJECT_UPDATE")) {
      mvc.perform(get(BASE).with(roles(role))).andExpect(status().isForbidden());
    }
    mvc.perform(get(BASE)).andExpect(status().isUnauthorized());
  }

  @Test
  void approveIsForApprovalAndSystemAdminWithTheLegacyMessageText() throws Exception {
    mvc.perform(post(BASE + "/approve").with(roles("RESULTS_APPROVAL")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.messages[0].text").value(
            "Amalgamation Approval succeeded. An email has been sent to notify the submission user."));
    mvc.perform(post(BASE + "/approve").with(roles("RESULTS_SYSTEM_ADMIN"))).andExpect(status().isOk());
    for (String role : List.of("RESULTS_PREVIEW", "RESULTS_DECLARATION", "RESULTS_VIEW_ONLY")) {
      mvc.perform(post(BASE + "/approve").with(roles(role))).andExpect(status().isForbidden());
    }
  }

  @Test
  void notApproveIsAlsoGrantedToPreviewersAsInLegacy() throws Exception {
    for (String role : List.of("RESULTS_PREVIEW", "RESULTS_APPROVAL", "RESULTS_SYSTEM_ADMIN")) {
      mvc.perform(post(BASE + "/reject").with(roles(role)).contentType(MediaType.APPLICATION_JSON)
          .content("{\"rejectNote\":\"Too small\"}")).andExpect(status().isOk());
    }
    verify(service, org.mockito.Mockito.times(3)).reject(eq(55L), eq("Too small"), any());
    mvc.perform(post(BASE + "/reject").with(roles("RESULTS_DECLARATION")).contentType(MediaType.APPLICATION_JSON)
        .content("{}")).andExpect(status().isForbidden());
  }

  @Test
  void preApproveIsForPreviewersOnly() throws Exception {
    mvc.perform(post(BASE + "/pre-approve").with(roles("RESULTS_PREVIEW")).contentType(MediaType.APPLICATION_JSON)
        .content("{\"comment\":\"ok\"}")).andExpect(status().isOk());
    verify(service).preApprove(eq(55L), eq("ok"), any());
    for (String role : List.of("RESULTS_APPROVAL", "RESULTS_SYSTEM_ADMIN", "RESULTS_DECLARATION")) {
      mvc.perform(post(BASE + "/pre-approve").with(roles(role))).andExpect(status().isForbidden());
    }
  }

  @Test
  void missingReasonIsThe422LegacyText() throws Exception {
    when(service.reject(anyLong(), any(), any())).thenThrow(new BusinessRuleException(RuleViolation.fieldError(
        "rejectNote", "results.web.error.usr.cannot.be.blank.reject", "Reject Reason")));
    mvc.perform(post(BASE + "/reject").with(roles("RESULTS_APPROVAL")))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.subErrors[0].message").value("Reject Reason field cannot be blank when rejecting."));
  }

  @Test
  void forbiddenCallsNeverReachTheService() throws Exception {
    mvc.perform(post(BASE + "/approve").with(roles("RESULTS_UPDATE"))).andExpect(status().isForbidden());
    verify(service, never()).approve(anyLong(), any());
  }
}
