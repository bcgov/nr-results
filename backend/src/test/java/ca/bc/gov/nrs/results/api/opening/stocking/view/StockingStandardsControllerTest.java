package ca.bc.gov.nrs.results.api.opening.stocking.view;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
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
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * RESULTS310 role gates (ACTION_LNK): the screen and its layer grid VIEW..ADMIN; Approved Variation,
 * Site Plan Amendment, Correction, Minor Amendment, Major Amendment and Submit Amendment
 * UPD / DECL / APPR / ADMIN only.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "spring.messages.basename=messages/legacy,messages/results")
class StockingStandardsControllerTest {

  private static final String BASE = "/api/v1/results/openings/42/stocking-standards";
  private static final String BODY = "{\"keyCheck\":null,\"openingRevisionCount\":3}";

  @Autowired
  MockMvc mvc;

  @MockitoBean
  Ssu310Service service;

  @MockitoBean
  UserContextService users;

  @BeforeEach
  void setUp() {
    when(users.current()).thenReturn(new UserContext("IDIR\\X", "RESULTS_UPDATE", true, 1L, "D", "", ""));
    when(service.get(anyLong(), any())).thenReturn(new Ssu310Screen("APP", "2010-01-01", 3L, "N", List.of()));
    when(service.layers(anyLong(), anyLong(), any())).thenReturn(List.of(new Ssu310Layer("I - Inventory Layer",
        "FD/1", "", "1200", "700", "600", "2", "", "", "", "", "")));
    when(service.createAmendment(anyLong(), any(), any())).thenReturn(
        new Ssu310ActionResult(true, List.of(UiMessage.info("Save successful."))));
    when(service.submitAmendment(anyLong(), any(), any())).thenReturn(
        new Ssu310ActionResult(true, List.of(UiMessage.info("Save successful."))));
  }

  private static RequestPostProcessor roles(String... r) {
    return jwt().jwt(j -> j.claim("client_roles", List.of(r)));
  }

  @ParameterizedTest
  @ValueSource(strings = {"RESULTS_VIEW_ONLY", "RESULTS_REPORTING", "RESULTS_UPDATE", "RESULTS_DECLARATION",
      "RESULTS_APPROVAL", "RESULTS_SYSTEM_ADMIN"})
  void everyOpeningRoleMayViewTheScreenAndLayers(String role) throws Exception {
    mvc.perform(get(BASE).with(roles(role))).andExpect(status().isOk())
        .andExpect(jsonPath("$.openingStatusCode").value("APP"));
    mvc.perform(get(BASE + "/units/100/layers").with(roles(role))).andExpect(status().isOk())
        .andExpect(jsonPath("$[0].preferredSpecies").value("FD/1"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"RESULTS_PREVIEW", "RESULTS_PROJECT_UPDATE", "RESULTS_PROJECT_VIEW"})
  void otherRolesMayNotView(String role) throws Exception {
    mvc.perform(get(BASE).with(roles(role))).andExpect(status().isForbidden());
    mvc.perform(get(BASE + "/units/100/layers").with(roles(role))).andExpect(status().isForbidden());
  }

  static Stream<Arguments> buttons() {
    return Stream.of("approved-variation", "site-plan-amendment", "correction", "minor-amendment", "amendment",
        "submit-amendment").flatMap(b -> Stream.of(Arguments.of(b, "RESULTS_UPDATE", true),
            Arguments.of(b, "RESULTS_DECLARATION", true), Arguments.of(b, "RESULTS_APPROVAL", true),
            Arguments.of(b, "RESULTS_SYSTEM_ADMIN", true), Arguments.of(b, "RESULTS_VIEW_ONLY", false),
            Arguments.of(b, "RESULTS_REPORTING", false), Arguments.of(b, "RESULTS_PREVIEW", false)));
  }

  @ParameterizedTest
  @MethodSource("buttons")
  void buttonsFollowTheirLegacyActionGrant(String button, String role, boolean allowed) throws Exception {
    var res = mvc.perform(post(BASE + "/" + button).with(roles(role)).contentType(MediaType.APPLICATION_JSON)
        .content(BODY));
    if (!allowed) {
      res.andExpect(status().isForbidden());
    } else if (button.equals("amendment") || button.equals("submit-amendment")) {
      res.andExpect(status().isOk()).andExpect(jsonPath("$.messages[0].text").value("Save successful."));
    } else {
      res.andExpect(status().isNoContent());
    }
  }

  @Test
  void changeModeRefusalIs422WithTheLegacyText() throws Exception {
    doThrow(new BusinessRuleException(RuleViolation.error("results.web.usr.database.record.openingInAmdStatus")))
        .when(service).checkChangeMode(eq(42L), eq(Ssu310ChangeMode.CORRECTION), any());
    mvc.perform(post(BASE + "/correction").with(roles("RESULTS_UPDATE"))).andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.subErrors[0].message").value(
            "Corrections and Minor Amendments cannot be applied to openings that are currently being amended."));
  }

  @Test
  void unauthenticatedIsRefused() throws Exception {
    mvc.perform(get(BASE)).andExpect(status().isUnauthorized());
  }
}
