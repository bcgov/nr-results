package ca.bc.gov.nrs.results.api.opening.activity.maintain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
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
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** RESULTS317 gates: entry by RESULTS317MNTACTRSLTSACTION, Save / Delete by their legacy button actions. */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "spring.messages.basename=messages/legacy,messages/results")
class MaintainActivityControllerTest {

  private static final String BASE = "/api/v1/results/openings/42/activity-details";

  @Autowired
  MockMvc mvc;

  @MockitoBean
  Act317Service service;

  @MockitoBean
  UserContextService users;

  private static final UserContext USER = new UserContext("IDIR\\X", "RESULTS_UPDATE", true, 1L, "D", "", "");
  private static final Act317Views.Screen SCREEN = new Act317Views.Screen(42L, null, true, false, false, List.of());

  @BeforeEach
  void setUp() {
    when(users.current()).thenReturn(USER);
    when(service.blank(anyLong(), any())).thenReturn(SCREEN);
    when(service.screen(anyLong(), anyLong(), any())).thenReturn(SCREEN);
    when(service.save(anyLong(), any(), any(), any())).thenReturn(SCREEN);
    when(service.delete(anyLong(), anyLong(), any(), any())).thenReturn(new Act317Views.Deleted(42L, 9L, List.of()));
  }

  private static RequestPostProcessor roles(String... r) {
    return jwt().jwt(j -> j.claim("client_roles", List.of(r)));
  }

  @Test
  void viewOnlyAndReportingMayOpenButNotSaveOrDelete() throws Exception {
    for (String role : List.of("RESULTS_VIEW_ONLY", "RESULTS_REPORTING")) {
      mvc.perform(get(BASE + "/9").with(roles(role))).andExpect(status().isOk());
      mvc.perform(get(BASE + "/new").with(roles(role))).andExpect(status().isOk());
      mvc.perform(post(BASE).with(roles(role)).contentType(MediaType.APPLICATION_JSON).content("{}"))
          .andExpect(status().isForbidden());
      mvc.perform(put(BASE + "/9").with(roles(role)).contentType(MediaType.APPLICATION_JSON).content("{}"))
          .andExpect(status().isForbidden());
      mvc.perform(delete(BASE + "/9").with(roles(role)).contentType(MediaType.APPLICATION_JSON).content("{}"))
          .andExpect(status().isForbidden());
    }
  }

  @Test
  void previewAndProjectRolesMayNotEnter() throws Exception {
    for (String role : List.of("RESULTS_PREVIEW", "RESULTS_PROJECT_UPDATE", "RESULTS_PROJECT_VIEW")) {
      mvc.perform(get(BASE + "/9").with(roles(role))).andExpect(status().isForbidden());
    }
  }

  @Test
  void updateDeclarationApprovalAdminMaySaveAndDelete() throws Exception {
    for (String role : List.of("RESULTS_UPDATE", "RESULTS_DECLARATION", "RESULTS_APPROVAL", "RESULTS_SYSTEM_ADMIN")) {
      mvc.perform(post(BASE).with(roles(role)).contentType(MediaType.APPLICATION_JSON).content("{}"))
          .andExpect(status().isOk());
      mvc.perform(put(BASE + "/9").with(roles(role)).contentType(MediaType.APPLICATION_JSON).content("{}"))
          .andExpect(status().isOk());
      mvc.perform(delete(BASE + "/9").with(roles(role)).contentType(MediaType.APPLICATION_JSON)
              .content("{\"revisionCount\":3}"))
          .andExpect(status().isOk());
    }
    verify(service, org.mockito.Mockito.atLeastOnce()).save(eq(42L), isNull(), any(), any());
  }

  @Test
  void callerCarriesSystemAdminAndProjectUpdate() throws Exception {
    mvc.perform(get(BASE + "/9").with(roles("RESULTS_UPDATE", "RESULTS_PROJECT_UPDATE"))).andExpect(status().isOk());
    ArgumentCaptor<Act317Service.Caller> c = ArgumentCaptor.forClass(Act317Service.Caller.class);
    verify(service).screen(eq(42L), eq(9L), c.capture());
    assertThat(c.getValue().projectUpdate()).isTrue();
    assertThat(c.getValue().systemAdmin()).isFalse();
    assertThat(c.getValue().projectIdEnabled()).isTrue();
  }

  @Test
  void businessRulesAre422WithTheLegacyText() throws Exception {
    when(service.save(anyLong(), anyLong(), any(), any())).thenThrow(new BusinessRuleException(
        RuleViolation.error("results.web.error.seedlot.record.required")));
    mvc.perform(put(BASE + "/9").with(roles("RESULTS_UPDATE")).contentType(MediaType.APPLICATION_JSON).content("{}"))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.subErrors[0].message").value(
            "If Activity Base = PL and there is a completion date then at least one planting stock record is "
                + "required."));
  }
}
