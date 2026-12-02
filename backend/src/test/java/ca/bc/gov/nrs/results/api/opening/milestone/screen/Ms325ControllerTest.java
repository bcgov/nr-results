package ca.bc.gov.nrs.results.api.opening.milestone.screen;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.security.ResultsAuthoritiesConverter;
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

/**
 * RESULTS325 / 326 gates: the screen by RESULTS325MILESTONESACTION (all main roles but Preview), Save, Undeclare
 * and the RESULTS326 confirmation (Update + Authorized) by System Admin, Approval and Declaration only.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "spring.messages.basename=messages/legacy,messages/results")
class Ms325ControllerTest {

  private static final String BASE = "/api/v1/results/openings/42/milestones";
  private static final UserContext USER = new UserContext("IDIR\\X", "RESULTS_DECLARATION", true, 1L, "D", "", "");
  private static final Ms325Views.Screen SCREEN = new Ms325Views.Screen(42L, "HARVEST", true, false, List.of());
  private static final List<String> DECLARERS =
      List.of("RESULTS_DECLARATION", "RESULTS_APPROVAL", "RESULTS_SYSTEM_ADMIN");
  private static final List<String> OTHERS = List.of("RESULTS_VIEW_ONLY", "RESULTS_REPORTING", "RESULTS_UPDATE");
  private static final String DECLARE = "{\"stockingStandardUnitId\":5,\"silvMilestoneType\":\"FG\","
      + "\"revisionCount\":3,\"declaredDate\":\"2026-01-01\",\"authorized\":true,\"comments\":[]}";
  private static final String UNDECLARE = "{\"stockingStandardUnitId\":5,\"silvMilestoneType\":\"FG\","
      + "\"revisionCount\":3,\"undeclareReason\":\"r\"}";

  @Autowired
  MockMvc mvc;

  @MockitoBean
  Ms325Service service;

  @MockitoBean
  UserContextService users;

  @BeforeEach
  void setUp() {
    when(users.current()).thenReturn(USER);
    when(service.get(anyLong(), any())).thenReturn(SCREEN);
    when(service.declare(anyLong(), any(), any())).thenReturn(SCREEN);
    when(service.undeclare(anyLong(), any(), any())).thenReturn(SCREEN);
    when(service.authorize(anyLong(), any())).thenReturn(new Ms325Views.Authorization("42", "A1", "IDIR\\X"));
  }

  private static RequestPostProcessor roles(String... r) {
    return jwt().jwt(j -> j.claim("client_roles", List.of(r))).authorities(new ResultsAuthoritiesConverter());
  }

  @Test
  void everyScreenRoleMayView() throws Exception {
    for (String role : List.of("RESULTS_VIEW_ONLY", "RESULTS_REPORTING", "RESULTS_UPDATE", "RESULTS_DECLARATION",
        "RESULTS_APPROVAL", "RESULTS_SYSTEM_ADMIN")) {
      mvc.perform(get(BASE).with(roles(role))).andExpect(status().isOk())
          .andExpect(jsonPath("$.complianceDateInd").value("HARVEST"));
    }
    mvc.perform(get(BASE).with(roles("RESULTS_PREVIEW"))).andExpect(status().isForbidden());
  }

  @Test
  void onlyDeclarersMaySaveUndeclareOrAuthorize() throws Exception {
    for (String role : OTHERS) {
      mvc.perform(put(BASE).contentType(MediaType.APPLICATION_JSON).content(DECLARE).with(roles(role)))
          .andExpect(status().isForbidden());
      mvc.perform(post(BASE + "/undeclare").contentType(MediaType.APPLICATION_JSON).content(UNDECLARE)
          .with(roles(role))).andExpect(status().isForbidden());
      mvc.perform(post(BASE + "/authorization").with(roles(role))).andExpect(status().isForbidden());
    }
    verify(service, never()).declare(anyLong(), any(), any());
    verify(service, never()).undeclare(anyLong(), any(), any());
    verify(service, never()).authorize(anyLong(), any());
    for (String role : DECLARERS) {
      mvc.perform(put(BASE).contentType(MediaType.APPLICATION_JSON).content(DECLARE).with(roles(role)))
          .andExpect(status().isOk());
      mvc.perform(post(BASE + "/undeclare").contentType(MediaType.APPLICATION_JSON).content(UNDECLARE)
          .with(roles(role))).andExpect(status().isOk());
      mvc.perform(post(BASE + "/authorization").with(roles(role))).andExpect(status().isOk())
          .andExpect(jsonPath("$.licenceNumber").value("A1"));
    }
  }

  @Test
  void ruleFailuresAre422WithTheLegacyText() throws Exception {
    when(service.declare(anyLong(), any(), any())).thenThrow(new BusinessRuleException(List.of(
        RuleViolation.fieldError("declaredDate", "sil.error.usr.field.lessthanequal", "Declared Date",
            "Today's Date"))));
    mvc.perform(put(BASE).contentType(MediaType.APPLICATION_JSON).content(DECLARE).with(roles("RESULTS_APPROVAL")))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.subErrors[0].message")
            .value("Declared Date must be less than or equal to Today's Date."))
        .andExpect(jsonPath("$.subErrors[0].field").value("declaredDate"));
    when(service.undeclare(anyLong(), any(), any())).thenThrow(new BusinessRuleException(List.of(
        RuleViolation.error("results.web.usr.database.record.FGDeclDue"))));
    mvc.perform(post(BASE + "/undeclare").contentType(MediaType.APPLICATION_JSON).content(UNDECLARE)
        .with(roles("RESULTS_APPROVAL")))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.subErrors[0].message").value(
            "Free Growing Milestone declaration date cannot be earlier than due date -- amendment required."));
  }
}
