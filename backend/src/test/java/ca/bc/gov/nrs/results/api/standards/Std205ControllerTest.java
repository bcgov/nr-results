package ca.bc.gov.nrs.results.api.standards;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import java.io.ByteArrayInputStream;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** RESULTS205 / RESULTS206 gates: the legacy screen / button action and the DB action of the package call. */
// Permission-gate tests send one generic body to every endpoint, so unknown fields are
// expected here; everywhere else the API refuses them (application.properties).
@org.springframework.test.context.TestPropertySource(properties = "spring.jackson.deserialization.fail-on-unknown-properties=false")
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "spring.messages.basename=messages/legacy,messages/results")
class Std205ControllerTest {

  static final String BASE = "/api/v1/results/standards-regimes/5";

  @Autowired
  MockMvc mvc;

  @MockitoBean
  Std205Service service;

  @MockitoBean
  Std206Service std206;

  @MockitoBean
  UserContextService users;

  static final UserContext USER = new UserContext("IDIR\\X", "RESULTS_APPROVAL", true, 10L, "D", "", "");

  @BeforeEach
  void setUp() {
    Std205Screen screen = new Std205Screen(Std205ServiceTest.view("SUB", ""),
        new Std205Screen.Buttons(true, true, false, true, true, true), null);
    Std205Requests.Result result = new Std205Requests.Result(List.of("Save successful."), screen);
    when(users.current()).thenReturn(USER);
    when(service.screen(anyLong(), any(), any())).thenReturn(screen);
    when(service.approve(anyLong(), any(), any())).thenReturn(result);
    when(service.notApprove(anyLong(), any(), any())).thenReturn(result);
    when(service.preApprove(anyLong(), any(), any())).thenReturn(result);
    when(service.attachment(anyLong(), anyLong())).thenAnswer(i -> new Std205Service.Content("plan.pdf",
        "application/pdf", new ByteArrayInputStream(new byte[] {1, 2})));
    when(std206.list(anyLong(), any())).thenReturn(new Std206Service.Std206List(42L,
        List.of(new Std206Service.Row(1L, 5L)), List.of()));
  }

  private static RequestPostProcessor roles(String... r) {
    return jwt().jwt(j -> j.claim("client_roles", List.of(r)));
  }

  private ResultActions postJson(String path, String... roles) throws Exception {
    return mvc.perform(post(BASE + path)
        .with(roles(roles)).contentType(MediaType.APPLICATION_JSON).content("{\"revisionCount\":3}"));
  }

  @Test
  void everyMainRoleMayViewButNotProjectOrPreviewAlone() throws Exception {
    for (String role : List.of("RESULTS_VIEW_ONLY", "RESULTS_REPORTING", "RESULTS_UPDATE", "RESULTS_DECLARATION",
        "RESULTS_APPROVAL", "RESULTS_SYSTEM_ADMIN")) {
      mvc.perform(get(BASE + "/proposal").with(roles(role))).andExpect(status().isOk())
          .andExpect(jsonPath("$.buttons.approveEnabled").value(true));
    }
    mvc.perform(get(BASE + "/proposal").with(roles("RESULTS_PREVIEW"))).andExpect(status().isForbidden());
    mvc.perform(get(BASE + "/proposal").with(roles("RESULTS_PROJECT_UPDATE"))).andExpect(status().isForbidden());
  }

  @Test
  void approveNeedsApprovalOrSystemAdmin() throws Exception {
    postJson("/proposal/approve", "RESULTS_APPROVAL").andExpect(status().isOk())
        .andExpect(jsonPath("$.messages[0]").value("Save successful."));
    postJson("/proposal/approve", "RESULTS_SYSTEM_ADMIN").andExpect(status().isOk());
    for (String role : List.of("RESULTS_DECLARATION", "RESULTS_PREVIEW", "RESULTS_VIEW_ONLY")) {
      postJson("/proposal/approve", role).andExpect(status().isForbidden());
    }
  }

  @Test
  void notApproveNeedsTheRejectDbAction() throws Exception {
    postJson("/proposal/not-approve", "RESULTS_APPROVAL").andExpect(status().isOk());
    postJson("/proposal/not-approve", "RESULTS_SYSTEM_ADMIN").andExpect(status().isOk());
    // RESULTS_PREVIEW holds the Not Approve button but not RESULTS_505_STDS_PROPOSAL.REJECT (legacy DB refusal).
    postJson("/proposal/not-approve", "RESULTS_PREVIEW", "RESULTS_DECLARATION").andExpect(status().isForbidden());
    postJson("/proposal/not-approve", "RESULTS_PREVIEW", "RESULTS_APPROVAL").andExpect(status().isOk());
  }

  @Test
  void preApproveNeedsPreviewAndScreenEntry() throws Exception {
    postJson("/proposal/pre-approve", "RESULTS_PREVIEW", "RESULTS_DECLARATION").andExpect(status().isOk());
    postJson("/proposal/pre-approve", "RESULTS_PREVIEW").andExpect(status().isForbidden());
    postJson("/proposal/pre-approve", "RESULTS_APPROVAL").andExpect(status().isForbidden());
    postJson("/proposal/pre-approve", "RESULTS_SYSTEM_ADMIN").andExpect(status().isForbidden());
  }

  @Test
  void attachmentViewDownloadsUnderItsName() throws Exception {
    mvc.perform(get(BASE + "/attachments/7/content").with(roles("RESULTS_VIEW_ONLY")))
        .andExpect(status().isOk())
        .andExpect(header().string("Content-Disposition", "attachment; filename=\"plan.pdf\""));
    mvc.perform(get(BASE + "/attachments/7/content").with(roles("RESULTS_PREVIEW")))
        .andExpect(status().isForbidden());
  }

  @Test
  void std206ListIsOpenToEveryMainRole() throws Exception {
    mvc.perform(get("/api/v1/results/openings/42/standards-units/regimes").with(roles("RESULTS_VIEW_ONLY")))
        .andExpect(status().isOk()).andExpect(jsonPath("$.rows[0].standardsRegimeId").value(5));
    mvc.perform(get("/api/v1/results/openings/42/standards-units/regimes").with(roles("RESULTS_PREVIEW")))
        .andExpect(status().isForbidden());
  }

  @Test
  void unauthenticatedIsRejected() throws Exception {
    mvc.perform(post(BASE + "/proposal/approve")).andExpect(status().is4xxClientError());
  }
}
