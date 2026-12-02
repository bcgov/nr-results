package ca.bc.gov.nrs.results.api.opening.annualsilv;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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

/** RESULTS341 endpoints, each gated by its legacy WebADE button action (webade-action-grants.csv). */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "spring.messages.basename=messages/legacy,messages/results")
class Annual341ControllerTest {

  private static final String BASE = "/api/v1/results/annual-silviculture";
  private static final String BODY = "{\"orgUnitNo\":\"1817\",\"forestFileId\":\"A1\",\"fiscalYear\":\"2026\","
      + "\"baseCode\":\"PL\",\"fundSourceCode\":\"FTL\",\"area\":\"1\",\"revisionCount\":2}";

  @Autowired
  MockMvc mvc;

  @MockitoBean
  Annual341Service service;

  @MockitoBean
  UserContextService users;

  @BeforeEach
  void setUp() {
    when(users.current()).thenReturn(new UserContext("IDIR\\X", "RESULTS_UPDATE", true, 1817L, "D", "", ""));
  }

  private static RequestPostProcessor roles(String... r) {
    return jwt().jwt(j -> j.claim("client_roles", List.of(r)));
  }

  @Test
  void goIsForEveryRoleThatCanOpenTheScreen() throws Exception {
    for (String role : List.of("RESULTS_VIEW_ONLY", "RESULTS_REPORTING", "RESULTS_UPDATE", "RESULTS_DECLARATION",
        "RESULTS_APPROVAL", "RESULTS_SYSTEM_ADMIN")) {
      mvc.perform(get(BASE).param("orgUnitNo", "1817").with(roles(role))).andExpect(status().isOk());
    }
    for (String role : List.of("RESULTS_PREVIEW", "RESULTS_PROJECT_UPDATE")) {
      mvc.perform(get(BASE).with(roles(role))).andExpect(status().isForbidden());
    }
    mvc.perform(get(BASE)).andExpect(status().isUnauthorized());
  }

  @Test
  void saveIsForDataEntryRoles() throws Exception {
    for (String role : List.of("RESULTS_UPDATE", "RESULTS_DECLARATION", "RESULTS_APPROVAL", "RESULTS_SYSTEM_ADMIN")) {
      mvc.perform(post(BASE + "/accomplishments").with(roles(role)).contentType(MediaType.APPLICATION_JSON)
          .content(BODY)).andExpect(status().isOk());
    }
    for (String role : List.of("RESULTS_VIEW_ONLY", "RESULTS_REPORTING")) {
      mvc.perform(post(BASE + "/accomplishments").with(roles(role)).contentType(MediaType.APPLICATION_JSON)
          .content(BODY)).andExpect(status().isForbidden());
    }
    verify(service, org.mockito.Mockito.times(4)).save(isNull(), any(), any());
  }

  @Test
  void updateNeedsSaveAndUpdate() throws Exception {
    mvc.perform(put(BASE + "/accomplishments/5").with(roles("RESULTS_UPDATE"))
        .contentType(MediaType.APPLICATION_JSON).content(BODY)).andExpect(status().isOk());
    verify(service).save(eq(5L), any(), any());
    mvc.perform(put(BASE + "/accomplishments/5").with(roles("RESULTS_VIEW_ONLY"))
        .contentType(MediaType.APPLICATION_JSON).content(BODY)).andExpect(status().isForbidden());
  }

  @Test
  void deleteIsForDataEntryRoles() throws Exception {
    mvc.perform(delete(BASE + "/accomplishments/5").param("revisionCount", "2").with(roles("RESULTS_APPROVAL")))
        .andExpect(status().isOk());
    verify(service).delete(eq(5L), eq(2L), any());
    mvc.perform(delete(BASE + "/accomplishments/5").param("revisionCount", "2").with(roles("RESULTS_REPORTING")))
        .andExpect(status().isForbidden());
  }

  @Test
  void ruleFailuresAre422WithTheLegacyText() throws Exception {
    when(service.save(any(), any(), any())).thenThrow(new BusinessRuleException(
        RuleViolation.error("results.web.usr.database.record.summDup")));
    mvc.perform(post(BASE + "/accomplishments").with(roles("RESULTS_UPDATE"))
            .contentType(MediaType.APPLICATION_JSON).content(BODY))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.subErrors[0].message")
            .value("The Activity entered already exists for the Licence and Fiscal Year."));
  }

  @Test
  void forbiddenCallsNeverReachTheService() throws Exception {
    mvc.perform(delete(BASE + "/accomplishments/5").param("revisionCount", "2").with(roles("RESULTS_VIEW_ONLY")))
        .andExpect(status().isForbidden());
    verify(service, never()).delete(anyLong(), anyLong(), any());
  }
}
