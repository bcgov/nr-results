package ca.bc.gov.nrs.results.api.admin.activitycodes;

import static org.mockito.ArgumentMatchers.any;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** RESULTS510 gates: every RESULTS510ACTIVITYMAINTACTION action is RESULTS_SYSTEM_ADMIN only. */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "spring.messages.basename=messages/legacy,messages/results")
class Act510ControllerTest {

  @Autowired
  MockMvc mvc;

  @MockitoBean
  Act510Service service;

  @MockitoBean
  UserContextService users;

  static final UserContext USER = new UserContext("IDIR\\SA", "RESULTS_SYSTEM_ADMIN", true, 1L, "H", "", "");
  static final Act510List LIST = new Act510List("PL", "", List.of(
      new Act510Xref(7L, "PL", "CA", "", "HA", "1.5", "Planting / Container", 1L)));

  @BeforeEach
  void setUp() {
    when(users.current()).thenReturn(USER);
    when(service.list(any(), any())).thenReturn(LIST);
    when(service.save(any(), any())).thenReturn(LIST);
  }

  static RequestPostProcessor roles(String... r) {
    return jwt().jwt(j -> j.claim("client_roles", List.of(r)));
  }

  @Test
  void systemAdminMayGoAndSave() throws Exception {
    mvc.perform(get("/api/v1/results/admin/activity-codes?baseCode=PL").with(roles("RESULTS_SYSTEM_ADMIN")))
        .andExpect(status().isOk()).andExpect(jsonPath("$.rows[0].estimatedUnitCost").value("1.5"));
    mvc.perform(post("/api/v1/results/admin/activity-codes").with(roles("RESULTS_SYSTEM_ADMIN"))
            .contentType(MediaType.APPLICATION_JSON).content("{\"silvBaseCode\":\"PL\"}"))
        .andExpect(status().isOk());
  }

  @ParameterizedTest
  @ValueSource(strings = {"RESULTS_APPROVAL", "RESULTS_DECLARATION", "RESULTS_UPDATE", "RESULTS_VIEW_ONLY",
      "RESULTS_REPORTING", "RESULTS_PROJECT_UPDATE"})
  void everyOtherRoleIsRefused(String role) throws Exception {
    mvc.perform(get("/api/v1/results/admin/activity-codes?baseCode=PL").with(roles(role)))
        .andExpect(status().isForbidden());
    mvc.perform(post("/api/v1/results/admin/activity-codes").with(roles(role))
            .contentType(MediaType.APPLICATION_JSON).content("{}"))
        .andExpect(status().isForbidden());
  }

  @Test
  void ruleFailuresAre422WithTheLegacyText() throws Exception {
    when(service.save(any(), any())).thenThrow(new BusinessRuleException(
        RuleViolation.error("results.web.usr.database.record.duplicate.combo")));
    mvc.perform(post("/api/v1/results/admin/activity-codes").with(roles("RESULTS_SYSTEM_ADMIN"))
            .contentType(MediaType.APPLICATION_JSON).content("{}"))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.subErrors[0].message")
            .value("This Base, Technique and Method combination already exists."));
  }
}
