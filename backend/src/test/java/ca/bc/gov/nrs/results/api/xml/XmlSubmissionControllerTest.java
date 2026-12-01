package ca.bc.gov.nrs.results.api.xml;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ca.bc.gov.nrs.results.api.security.ResultsAuthoritiesConverter;
import java.io.ByteArrayInputStream;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Role gates of the XML submission API: data-entry roles (RESULTS_UPDATE and above) only. */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {"spring.messages.basename=messages/legacy,messages/results",
    "results.xml.sweep.enabled=false"})
class XmlSubmissionControllerTest {

  @Autowired
  MockMvc mvc;

  @MockitoBean
  XmlSubmissionUploadService uploads;

  @MockitoBean
  XmlSubmissionQueryService queries;

  static final XmlSubmissionRecord REC = XmlSubmissionStoreTest.record(7, XmlSubmissionStatus.SUB, "BCEID\\A");
  static final XmlSubmissionUploadService.Submitter WHO =
      new XmlSubmissionUploadService.Submitter("BCEID\\A", "A", "a@b", false, List.of(), null);

  @BeforeEach
  void setUp() {
    when(uploads.currentSubmitter()).thenReturn(WHO);
    when(uploads.upload(any(), anyBoolean(), any())).thenReturn(REC);
    when(queries.list(any(), any(), any(), any())).thenReturn(
        new XmlSubmissionViews.ListView(List.of(XmlSubmissionViews.Summary.of(REC)), false));
    when(queries.detail(anyLong(), any())).thenReturn(
        new XmlSubmissionViews.Detail(XmlSubmissionViews.Summary.of(REC), null, ""));
    when(queries.original(anyLong(), any())).thenAnswer(a -> new XmlSubmissionQueryService.Download("my file.xml",
        new ByteArrayInputStream(new byte[] {60, 97, 47, 62})));
  }

  static RequestPostProcessor roles(String... r) {
    return jwt().jwt(j -> j.claim("client_roles", List.of(r))).authorities(new ResultsAuthoritiesConverter());
  }

  static final MockMultipartFile FILE = new MockMultipartFile("file", "s.xml", "application/xml", new byte[] {1});

  @Test
  void viewAndReportingRolesAreRefused() throws Exception {
    for (String role : List.of("RESULTS_VIEW_ONLY", "RESULTS_REPORTING")) {
      mvc.perform(multipart("/api/v1/results/xml-submissions").file(FILE).with(roles(role)))
          .andExpect(status().isForbidden());
      mvc.perform(get("/api/v1/results/xml-submissions").with(roles(role))).andExpect(status().isForbidden());
      mvc.perform(get("/api/v1/results/xml-submissions/7").with(roles(role))).andExpect(status().isForbidden());
      mvc.perform(get("/api/v1/results/xml-submissions/7/file").with(roles(role))).andExpect(status().isForbidden());
    }
  }

  @Test
  void dataEntryRolesMayUploadAndRead() throws Exception {
    for (String role : List.of("RESULTS_UPDATE_FOREST_CLIENT-00012345", "RESULTS_DECLARATION", "RESULTS_APPROVAL",
        "RESULTS_SYSTEM_ADMIN")) {
      mvc.perform(multipart("/api/v1/results/xml-submissions").file(FILE).param("validationOnly", "true")
              .with(roles(role)))
          .andExpect(status().isAccepted())
          .andExpect(jsonPath("$.submissionId").value(7))
          .andExpect(jsonPath("$.status").value("SUB"))
          .andExpect(jsonPath("$.statusDescription").value("Submitted"));
      mvc.perform(get("/api/v1/results/xml-submissions").param("status", "SUB").with(roles(role)))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.rows[0].fileName").value("f.xml"));
      mvc.perform(get("/api/v1/results/xml-submissions/7").with(roles(role)))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.summary.submissionId").value(7));
    }
    verify(uploads, org.mockito.Mockito.atLeastOnce()).upload(any(), eq(true), eq(WHO));
    verify(queries, org.mockito.Mockito.atLeastOnce()).list(eq("SUB"), isNull(), isNull(), eq(WHO));
  }

  @Test
  void theOriginalFileIsAnAttachmentDownload() throws Exception {
    mvc.perform(get("/api/v1/results/xml-submissions/7/file").with(roles("RESULTS_UPDATE")))
        .andExpect(status().isOk())
        .andExpect(header().string("Content-Disposition",
            org.hamcrest.Matchers.startsWith("attachment;")))
        .andExpect(header().string("X-Content-Type-Options", "nosniff"));
  }

  @Test
  void anonymousCallsAreUnauthorized() throws Exception {
    mvc.perform(get("/api/v1/results/xml-submissions")).andExpect(status().isUnauthorized());
  }

}
