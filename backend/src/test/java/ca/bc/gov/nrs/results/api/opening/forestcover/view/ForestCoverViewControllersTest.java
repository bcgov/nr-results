package ca.bc.gov.nrs.results.api.opening.forestcover.view;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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

/**
 * RESULTS320FORESTCOVSUMMACTION / RESULTS321OPENFORESTCOVACTION / RESULTS329FORESTCOVERHISTACTION:
 * VIEW, RPT, UPD, DECL, APPR, ADMIN.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "spring.messages.basename=messages/legacy,messages/results")
class ForestCoverViewControllersTest {

  private static final String BASE = "/api/v1/results/openings/42/forest-cover";

  @Autowired
  MockMvc mvc;

  @MockitoBean
  Fc320Service summary;

  @MockitoBean
  Fc321Service detail;

  @MockitoBean
  Fc329Service history;

  @MockitoBean
  UserContextService users;

  @BeforeEach
  void setUp() {
    when(users.current()).thenReturn(new UserContext("IDIR\\X", "RESULTS_VIEW_ONLY", true, 1L, "D", "", ""));
    when(summary.get(anyLong(), any())).thenReturn(
        new Fc320Summary("2020-01-02", "No", "FTML", true, false, true, true, List.of()));
    when(detail.get(anyLong(), any(), any(), any(), any(), any())).thenReturn(
        new Fc321Detail("", false, List.of(), -1, false, false, List.of(), List.of()));
    when(history.history(anyLong(), any())).thenReturn(
        List.of(new Fc329Row("2020-01-02", "2020-01-02", "1", "2", "3", "4", "10", "", "N", "C")));
  }

  private static RequestPostProcessor roles(String... r) {
    return jwt().jwt(j -> j.claim("client_roles", List.of(r)));
  }

  @ParameterizedTest
  @ValueSource(strings = {"RESULTS_VIEW_ONLY", "RESULTS_REPORTING", "RESULTS_UPDATE", "RESULTS_DECLARATION",
      "RESULTS_APPROVAL", "RESULTS_SYSTEM_ADMIN"})
  void everyOpeningRoleMayView(String role) throws Exception {
    mvc.perform(get(BASE).with(roles(role))).andExpect(status().isOk())
        .andExpect(jsonPath("$.newEnabled").value(true));
    mvc.perform(get(BASE + "/detail").with(roles(role))).andExpect(status().isOk())
        .andExpect(jsonPath("$.index").value(-1));
    mvc.perform(get(BASE + "/history").with(roles(role))).andExpect(status().isOk())
        .andExpect(jsonPath("$[0].history").value("C"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"RESULTS_PREVIEW", "RESULTS_PROJECT_UPDATE", "RESULTS_PROJECT_VIEW"})
  void otherRolesMayNot(String role) throws Exception {
    mvc.perform(get(BASE).with(roles(role))).andExpect(status().isForbidden());
    mvc.perform(get(BASE + "/detail").with(roles(role))).andExpect(status().isForbidden());
    mvc.perform(get(BASE + "/history").with(roles(role))).andExpect(status().isForbidden());
  }

  @Test
  void detailPassesThePagerParameters() throws Exception {
    mvc.perform(get(BASE + "/detail?landStatusDate=2019-01-02&forestCoverId=7&index=2&expectedCount=3")
        .with(roles("RESULTS_UPDATE"))).andExpect(status().isOk());
    verify(detail).get(eq(42L), eq("2019-01-02"), eq(7L), eq(2), eq(3), any());
    mvc.perform(get(BASE + "/detail").with(roles("RESULTS_UPDATE"))).andExpect(status().isOk());
    verify(detail).get(eq(42L), isNull(), isNull(), isNull(), isNull(), any());
  }

  @Test
  void aBadDateIsABadRequest() throws Exception {
    when(detail.get(anyLong(), eq("x"), any(), any(), any(), any()))
        .thenThrow(new IllegalArgumentException("landStatusDate must be YYYY-MM-DD"));
    mvc.perform(get(BASE + "/detail?landStatusDate=x").with(roles("RESULTS_UPDATE")))
        .andExpect(status().is4xxClientError());
  }
}
