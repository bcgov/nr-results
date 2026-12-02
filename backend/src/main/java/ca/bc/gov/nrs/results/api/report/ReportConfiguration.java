package ca.bc.gov.nrs.results.api.report;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The report catalog, read once at startup (docs/reports.md). */
@Configuration
public class ReportConfiguration {

  @Bean
  public ReportCatalog reportCatalog(
      @Value("${results.reports.location:" + ReportCatalog.DEFAULT_LOCATION + "}") String location) {
    return ReportCatalog.load(location, false);
  }
}
