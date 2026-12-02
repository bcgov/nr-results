package ca.bc.gov.nrs.results.api.opening.amalgamation.request;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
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
import ca.bc.gov.nrs.results.api.opening.amalgamation.request.Amg345Views.SubmitResult;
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

/** RESULTS345 endpoints, each gated by its legacy WebADE button action (webade-action-grants.csv). */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "spring.messages.basename=messages/legacy,messages/results")
class Amg345ControllerTest {

  private static final String BASE = "/api/v1/results/amalgamation-requests";
  private static final List<String> GRANTED = List.of("RESULTS_UPDATE", "RESULTS_DECLARATION", "RESULTS_APPROVAL",
      "RESULTS_SYSTEM_ADMIN");
  /** VIEW, RPT and PREV cannot open 345 (screens.md). */
  private static final List<String> DENIED = List.of("RESULTS_VIEW_ONLY", "RESULTS_REPORTING", "RESULTS_PREVIEW");

  @Autowired
  MockMvc mvc;

  @MockitoBean
  Amg345Service service;

  @MockitoBean
  UserContextService users;

  @BeforeEach
  void setUp() {
    when(users.current()).thenReturn(new UserContext("IDIR\\X", "RESULTS_UPDATE", true, 10L, "D", "", ""));
    when(service.submit(any(), any())).thenReturn(new SubmitResult(900, 70, List.of()));
  }

  private static RequestPostProcessor roles(String... r) {
    return jwt().jwt(j -> j.claim("client_roles", List.of(r)));
  }

  private void check(
      java.util.function.Supplier<org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder> req)
      throws Exception {
    for (String role : GRANTED) mvc.perform(req.get().with(roles(role))).andExpect(status().isOk());
    for (String role : DENIED) mvc.perform(req.get().with(roles(role))).andExpect(status().isForbidden());
  }

  @Test
  void entryAndGo() throws Exception {
    check(() -> get(BASE + "/openings/5"));
    check(() -> post(BASE + "/tombstone-search").contentType(MediaType.APPLICATION_JSON).content("{}"));
    mvc.perform(get(BASE + "/openings/5")).andExpect(status().isUnauthorized());
  }

  @Test
  void selectAsPrimaryAndAddToList() throws Exception {
    check(() -> post(BASE + "/select-primary").contentType(MediaType.APPLICATION_JSON).content("{\"openingId\":5}"));
    check(() -> post(BASE + "/add-to-list").contentType(MediaType.APPLICATION_JSON)
        .content("{\"openingId\":6,\"primaryOpeningId\":5,\"openingIds\":[]}"));
    verify(service, org.mockito.Mockito.times(4)).select(any(), eq(true), any());
    verify(service, org.mockito.Mockito.times(4)).select(any(), eq(false), any());
  }

  @Test
  void submitAmalgamation() throws Exception {
    check(() -> post(BASE).contentType(MediaType.APPLICATION_JSON)
        .content("{\"primaryOpeningId\":5,\"openingIds\":[6]}"));
    mvc.perform(post(BASE).with(roles("RESULTS_UPDATE")).contentType(MediaType.APPLICATION_JSON)
        .content("{\"primaryOpeningId\":5,\"openingIds\":[6]}"))
        .andExpect(jsonPath("$.newOpeningId").value(900))
        .andExpect(jsonPath("$.amalgamationId").value(70));
  }

  @Test
  void ruleFailuresAre422WithTheLegacyText() throws Exception {
    when(service.select(any(), anyBoolean(), any())).thenThrow(new BusinessRuleException(
        RuleViolation.error("results.web.error.usr.app.district.not.same")));
    mvc.perform(post(BASE + "/add-to-list").with(roles("RESULTS_UPDATE")).contentType(MediaType.APPLICATION_JSON)
            .content("{\"openingId\":6}"))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.subErrors[0].message")
            .value("Openings must belong to the same district in order to be amalgamated"));
  }

  @Test
  void forbiddenCallsNeverReachTheService() throws Exception {
    mvc.perform(post(BASE).with(roles("RESULTS_VIEW_ONLY")).contentType(MediaType.APPLICATION_JSON)
        .content("{\"primaryOpeningId\":5,\"openingIds\":[6]}")).andExpect(status().isForbidden());
    verify(service, never()).submit(any(), any());
    verify(service, never()).get(anyLong(), any());
  }
}
