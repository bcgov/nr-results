package ca.bc.gov.nrs.results.api.inbox;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ca.bc.gov.nrs.results.api.inbox.approval.InboxPreApproval.Preview;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import java.time.LocalDateTime;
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

/** Each RESULTS201 / 202 endpoint is gated by its legacy WebADE action (webade-action-grants.csv). */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "spring.messages.basename=messages/legacy,messages/results")
class Inbox201ControllerTest {

  private static final String ITEM = "{\"inboxType\":\"Amendment\",\"openingId\":1,\"opRevisionCount\":2}";

  @Autowired
  MockMvc mvc;

  @MockitoBean
  Inbox201SearchService search;

  @MockitoBean
  Inbox201ActionService actions;

  @MockitoBean
  PreviewPreApprovalService previews;

  @MockitoBean
  UserContextService users;

  @BeforeEach
  void setUp() {
    when(users.current()).thenReturn(new UserContext("IDIR\\X", "RESULTS_APPROVAL", true, 1L, "D", "", ""));
    Inbox201ActionResult ok = Inbox201ActionResult.of(List.of());
    when(actions.accept(any(), any())).thenReturn(ok);
    when(actions.approve(any(), any())).thenReturn(ok);
    when(actions.approveSelected(any(), any())).thenReturn(ok);
    when(actions.reject(any(), any(), any())).thenReturn(ok);
    when(actions.preApprove(any(), any(), any())).thenReturn(ok);
    when(actions.submit(any(), any())).thenReturn(ok);
    when(actions.delete(any(), any())).thenReturn(ok);
    when(search.search(any(), any())).thenReturn(new Inbox201SearchResult(List.of(), false, false, "", List.of()));
    when(previews.byId(7L)).thenReturn(new Preview(7L, "IDIR\\P", LocalDateTime.now(), "looks fine", 1L));
  }

  private static RequestPostProcessor roles(String... r) {
    return jwt().jwt(j -> j.claim("client_roles", List.of(r)));
  }

  private ResultActions call(String path, String body, String role) throws Exception {
    return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
        .post("/api/v1/results/inbox/" + path).with(roles(role))
        .contentType(MediaType.APPLICATION_JSON).content(body));
  }

  private void expect(String path, String body, List<String> allowed, List<String> refused) throws Exception {
    for (String r : allowed) call(path, body, r).andExpect(status().isOk());
    for (String r : refused) call(path, body, r).andExpect(status().isForbidden());
  }

  @Test
  void searchForEveryMainRoleButPreview() throws Exception {
    expect("search", "{}", List.of("RESULTS_VIEW_ONLY", "RESULTS_REPORTING", "RESULTS_UPDATE",
        "RESULTS_DECLARATION", "RESULTS_APPROVAL", "RESULTS_SYSTEM_ADMIN"), List.of("RESULTS_PREVIEW"));
  }

  @Test
  void acceptSubmitDeleteForUpdateDeclarationApprovalAdmin() throws Exception {
    for (String path : List.of("accept", "submit", "delete")) {
      expect(path, ITEM, List.of("RESULTS_UPDATE", "RESULTS_DECLARATION", "RESULTS_APPROVAL", "RESULTS_SYSTEM_ADMIN"),
          List.of("RESULTS_VIEW_ONLY", "RESULTS_PREVIEW", "RESULTS_REPORTING"));
    }
  }

  @Test
  void approveAndApproveSelectedForApprovalAndAdmin() throws Exception {
    expect("approve", ITEM, List.of("RESULTS_APPROVAL", "RESULTS_SYSTEM_ADMIN"),
        List.of("RESULTS_UPDATE", "RESULTS_DECLARATION", "RESULTS_PREVIEW"));
    expect("approve-selected", "{\"items\":[" + ITEM + "]}", List.of("RESULTS_APPROVAL", "RESULTS_SYSTEM_ADMIN"),
        List.of("RESULTS_UPDATE", "RESULTS_PREVIEW"));
  }

  @Test
  void notApproveForPreviewApprovalAdmin() throws Exception {
    expect("reject", "{\"item\":" + ITEM + ",\"rejectReason\":\"x\"}",
        List.of("RESULTS_PREVIEW", "RESULTS_APPROVAL", "RESULTS_SYSTEM_ADMIN"), List.of("RESULTS_UPDATE"));
  }

  @Test
  void preApproveForPreviewOnly() throws Exception {
    expect("pre-approve", "{\"item\":" + ITEM + ",\"previewerComment\":\"x\"}", List.of("RESULTS_PREVIEW"),
        List.of("RESULTS_APPROVAL", "RESULTS_SYSTEM_ADMIN", "RESULTS_UPDATE"));
  }

  @Test
  void previewCommentForEveryMainRole() throws Exception {
    mvc.perform(get("/api/v1/results/inbox/previews/7").with(roles("RESULTS_PREVIEW")))
        .andExpect(status().isOk()).andExpect(jsonPath("$.previewerComment").value("looks fine"));
    mvc.perform(get("/api/v1/results/inbox/previews/7").with(roles("RESULTS_PROJECT_VIEW")))
        .andExpect(status().isForbidden());
  }

  @Test
  void defaultsAndUnauthenticated() throws Exception {
    mvc.perform(get("/api/v1/results/inbox/defaults").with(roles("RESULTS_VIEW_ONLY"))).andExpect(status().isOk());
    mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/results/inbox/search").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}"))
        .andExpect(status().isUnauthorized());
  }
}
