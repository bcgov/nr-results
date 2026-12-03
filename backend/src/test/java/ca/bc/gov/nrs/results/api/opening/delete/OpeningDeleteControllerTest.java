package ca.bc.gov.nrs.results.api.opening.delete;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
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
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** DELETE /openings/{id} is gated by RESULTS301OPENINGINQUIRYACTION/Delete (APPROVAL, SYSTEM_ADMIN). */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "spring.messages.basename=messages/legacy,messages/results")
class OpeningDeleteControllerTest {

  private static final String BODY = "{\"keyCheck\":{\"openingId\":42,\"loaded\":{\"openingId\":\"42\"},"
      + "\"current\":{\"openingId\":\"42\"}},\"revisionCount\":9}";

  @Autowired
  MockMvc mvc;

  @MockitoBean
  OpeningDeleteService service;

  @MockitoBean
  UserContextService users;

  @BeforeEach
  void setUp() {
    when(users.current()).thenReturn(new UserContext("IDIR\\X", "RESULTS_APPROVAL", true, 1817L, "D", "", ""));
  }

  private static RequestPostProcessor roles(String... r) {
    return jwt().jwt(j -> j.claim("client_roles", List.of(r)));
  }

  private org.springframework.test.web.servlet.ResultActions call(RequestPostProcessor who) throws Exception {
    return mvc.perform(delete("/api/v1/results/openings/42").with(who)
        .contentType(MediaType.APPLICATION_JSON).content(BODY));
  }

  @Test
  void approverMayDelete() throws Exception {
    call(roles("RESULTS_APPROVAL")).andExpect(status().isNoContent());
    ArgumentCaptor<OpeningDeleteRequest> req = ArgumentCaptor.forClass(OpeningDeleteRequest.class);
    ArgumentCaptor<OpeningDeleteRules.Caller> caller = ArgumentCaptor.forClass(OpeningDeleteRules.Caller.class);
    verify(service).delete(eq(42L), req.capture(), caller.capture());
    assertThat(req.getValue().revisionCount()).isEqualTo(9L);
    assertThat(req.getValue().keyCheck().openingId()).isEqualTo(42L);
    assertThat(req.getValue().keyCheck().loaded().openingId()).isEqualTo("42");
    assertThat(caller.getValue().approval()).isTrue();
    assertThat(caller.getValue().systemAdmin()).isFalse();
  }

  @Test
  void systemAdminMayDelete() throws Exception {
    call(roles("RESULTS_SYSTEM_ADMIN")).andExpect(status().isNoContent());
    ArgumentCaptor<OpeningDeleteRules.Caller> caller = ArgumentCaptor.forClass(OpeningDeleteRules.Caller.class);
    verify(service).delete(eq(42L), any(), caller.capture());
    assertThat(caller.getValue().systemAdmin()).isTrue();
    assertThat(caller.getValue().approval()).isFalse();
  }

  @Test
  void otherRolesMayNot() throws Exception {
    for (String role : List.of("RESULTS_PREVIEW", "RESULTS_DECLARATION", "RESULTS_UPDATE", "RESULTS_REPORTING",
        "RESULTS_VIEW_ONLY", "RESULTS_PROJECT_UPDATE")) {
      call(roles(role)).andExpect(status().isForbidden());
    }
    verify(service, never()).delete(anyLong(), any(), any());
  }

  @Test
  void unauthenticatedIsRefused() throws Exception {
    mvc.perform(delete("/api/v1/results/openings/42").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(BODY))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void ruleFailuresAreTheLegacyMessagesAs422() throws Exception {
    doThrow(new BusinessRuleException(List.of(
        RuleViolation.error("results.web.error.opening.delete.cut.block"),
        RuleViolation.error("results.web.error.opening.delete", "Forest Covers"))))
        .when(service).delete(anyLong(), any(), any());
    call(roles("RESULTS_APPROVAL"))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.subErrors[0].message")
            .value("Opening cannot be deleted because the cut block status does not equal 'DD' or 'EE'."))
        .andExpect(jsonPath("$.subErrors[1].message")
            .value("Opening cannot be deleted because there are active Forest Covers."));
  }

  @Test
  void staleRevisionIsTheKeyedRecordModifiedText() throws Exception {
    doThrow(new BusinessRuleException(RuleViolation.error("results.web.usr.database.record.modified",
        "RESULTS_201_INBOX_SRCH", "REMOVE", "OPENING")))
        .when(service).delete(anyLong(), any(), any());
    call(roles("RESULTS_SYSTEM_ADMIN"))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.subErrors[0].message").value("Another user has modified this data, please reload"
            + " data before making changes. (Table OPENING Package/procedure RESULTS_201_INBOX_SRCH,REMOVE)"));
  }

  @Test
  void approverOutsideTheDistrictIs403() throws Exception {
    doThrow(new org.springframework.security.access.AccessDeniedException("district"))
        .when(service).delete(anyLong(), any(), any());
    call(roles("RESULTS_APPROVAL")).andExpect(status().isForbidden());
  }
}
