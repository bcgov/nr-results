package ca.bc.gov.nrs.results.api.opening.stocking.edit;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** RESULTS311 gates: the screen by its entry action, each write by its legacy button action (ACTION_LNK). */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "spring.messages.basename=messages/legacy,messages/results")
class StockingStandardEditControllerTest {

  private static final String BASE = "/api/v1/results/openings/42/stocking-standards";

  @Autowired
  MockMvc mvc;

  @MockitoBean
  Su311Service service;

  @MockitoBean
  UserContextService users;

  private static final UserContext USER = new UserContext("IDIR\\X", "RESULTS_UPDATE", true, 1L, "D", "", "");
  private static final Su311Views.Screen SCREEN = new Su311Views.Screen(42L, "COR", "correction", "Correction",
      "APP", 3L, "", false, "FTML", "DCK - Chilliwack", "ACME", List.of(), null, null, null, List.of());

  @BeforeEach
  void setUp() {
    when(users.current()).thenReturn(USER);
    when(service.screen(anyLong(), any(), anyString(), any())).thenReturn(SCREEN);
    when(service.saveSu(anyLong(), anyLong(), any(), any())).thenReturn(SCREEN);
    when(service.addSu(anyLong(), any(), any())).thenReturn(SCREEN);
    when(service.deleteSu(anyLong(), anyLong(), any(), any())).thenReturn(SCREEN);
    when(service.saveLayer(anyLong(), anyLong(), anyString(), any(), any())).thenReturn(SCREEN);
    when(service.convertLayers(anyLong(), anyLong(), any(), any())).thenReturn(SCREEN);
    when(service.copyLayers(anyLong(), anyLong(), any(), any())).thenReturn(SCREEN);
    when(service.saveSpecies(anyLong(), anyLong(), anyString(), anyBoolean(), any(), any())).thenReturn(SCREEN);
    when(service.saveComment(anyLong(), anyLong(), any(), any())).thenReturn(SCREEN);
  }

  private static RequestPostProcessor roles(String... r) {
    // MockMvc's jwt() does not run the app's JwtAuthenticationConverter; hasRole(...) needs its authorities.
    return jwt().jwt(j -> j.claim("client_roles", List.of(r))).authorities(new ResultsAuthoritiesConverter());
  }

  private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder b, String body) {
    return b.contentType(MediaType.APPLICATION_JSON).content(body);
  }

  @Test
  void viewOnlyMayOpenTheScreen() throws Exception {
    mvc.perform(get(BASE + "/7/edit").param("mode", "correction").with(roles("RESULTS_VIEW_ONLY")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.pageTitle").value("Correction"));
    verify(service).screen(eq(42L), eq(7L), eq("correction"), any());
    mvc.perform(get(BASE + "/edit").param("mode", "correction").with(roles("RESULTS_REPORTING")))
        .andExpect(status().isOk());
  }

  @Test
  void viewOnlyAndReportingMayNotWrite() throws Exception {
    for (String role : List.of("RESULTS_VIEW_ONLY", "RESULTS_REPORTING")) {
      mvc.perform(json(put(BASE + "/7/su"), "{}").with(roles(role))).andExpect(status().isForbidden());
      mvc.perform(json(post(BASE + "/edit/su"), "{}").with(roles(role))).andExpect(status().isForbidden());
      // Delete_Su, Delete Layer, Convert are granted to VIEW/RPT in ACTION_LNK; UPDATE / Save_Su stop them.
      mvc.perform(json(post(BASE + "/7/su/delete"), "{}").with(roles(role))).andExpect(status().isForbidden());
      mvc.perform(json(post(BASE + "/7/layers/4/delete"), "{}").with(roles(role))).andExpect(status().isForbidden());
      mvc.perform(json(post(BASE + "/7/layers/convert"), "{\"direction\":\"MULTI\"}").with(roles(role)))
          .andExpect(status().isForbidden());
      mvc.perform(json(post(BASE + "/7/copy-layers"), "{}").with(roles(role))).andExpect(status().isForbidden());
      mvc.perform(json(put(BASE + "/7/layers/4/species/preferred"), "{}").with(roles(role)))
          .andExpect(status().isForbidden());
      mvc.perform(json(put(BASE + "/7/rationale"), "{}").with(roles(role))).andExpect(status().isForbidden());
    }
  }

  @Test
  void updateRolesMayWrite() throws Exception {
    mvc.perform(json(put(BASE + "/7/su"), "{\"mode\":\"COR\"}").with(roles("RESULTS_UPDATE")))
        .andExpect(status().isOk());
    mvc.perform(json(post(BASE + "/edit/su"), "{\"mode\":\"COR\"}").with(roles("RESULTS_DECLARATION")))
        .andExpect(status().isOk());
    mvc.perform(json(post(BASE + "/7/su/delete"), "{}").with(roles("RESULTS_APPROVAL"))).andExpect(status().isOk());
    mvc.perform(json(put(BASE + "/7/layers/I"), "{}").with(roles("RESULTS_UPDATE"))).andExpect(status().isOk());
    mvc.perform(json(post(BASE + "/7/layers/convert"), "{\"direction\":\"SINGLE\"}").with(roles("RESULTS_UPDATE")))
        .andExpect(status().isOk());
    mvc.perform(json(post(BASE + "/7/copy-layers"), "{}").with(roles("RESULTS_UPDATE"))).andExpect(status().isOk());
    mvc.perform(json(put(BASE + "/7/layers/4/species/acceptable"), "{}").with(roles("RESULTS_SYSTEM_ADMIN")))
        .andExpect(status().isOk());
    verify(service).saveSpecies(eq(42L), eq(7L), eq("4"), eq(false), any(), any());
    mvc.perform(json(put(BASE + "/7/rationale"), "{}").with(roles("RESULTS_UPDATE"))).andExpect(status().isOk());
  }

  @Test
  void projectRolesMayNotOpenTheScreen() throws Exception {
    mvc.perform(get(BASE + "/7/edit").param("mode", "correction").with(roles("RESULTS_PROJECT_UPDATE")))
        .andExpect(status().isForbidden());
  }

  @Test
  void ruleFailuresAre422WithTheLegacyText() throws Exception {
    when(service.saveSu(anyLong(), anyLong(), any(), any())).thenThrow(new BusinessRuleException(
        RuleViolation.error("results.web.usr.database.record.openingInAmdStatus")));
    mvc.perform(json(put(BASE + "/7/su"), "{}").with(roles("RESULTS_UPDATE")))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.message").value(
            "Corrections and Minor Amendments cannot be applied to openings that are currently being amended."));
  }

  @Test
  void unauthenticatedIsRefused() throws Exception {
    mvc.perform(get(BASE + "/7/edit").param("mode", "correction")).andExpect(status().isUnauthorized());
  }
}
