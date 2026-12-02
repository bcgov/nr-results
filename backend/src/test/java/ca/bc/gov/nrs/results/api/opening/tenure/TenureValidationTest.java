package ca.bc.gov.nrs.results.api.opening.tenure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.tenure.CboaDao.CboaKey;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.IncorrectResultSizeDataAccessException;

/** RESULTS_TENURE_VALIDATION (PROCEDURES/V7.02430), branch by branch. */
class TenureValidationTest {

  private TenureValidationDao dao;
  private CboaDao cboa;
  private TenureValidation v;

  @BeforeEach
  void setUp() {
    dao = mock(TenureValidationDao.class);
    cboa = mock(CboaDao.class);
    v = new TenureValidation(dao, cboa);
  }

  private static List<String> keys(TenureValidation.Result r) {
    return r.errors().stream().map(RuleViolation::key).toList();
  }

  @Test
  void blockFoundInCboaResolvesEveryValueFromThatRow() {
    TenureValues in = new TenureValues("A12345", null, "B1", null);
    when(cboa.resolveByBlock(in)).thenReturn(List.of(new CboaKey(1L, "A12345", " ", "B1", "TM1", null)));
    when(dao.markDistrict("TM1")).thenReturn(1817L);

    TenureValidation.Result r = v.validate(1817L, "FTML", in);

    assertThat(r.ok()).isTrue();
    assertThat(r.tenure()).isEqualTo(new TenureValues("A12345", " ", "B1", "TM1"));
  }

  @Test
  void tenureMandatoryForTheCategoryWhenLicenceOrBlockMissing() {
    when(dao.tenureRequired("FTML")).thenReturn(true);
    when(dao.licenceCount("A12345")).thenReturn(1);
    TenureValidation.Result r = v.validate(1817L, "FTML", new TenureValues("A12345", null, null, null));
    assertThat(keys(r)).containsExactly("results.web.usr.database.tenure.mandatory");
    // Inputs come back unchanged on error.
    assertThat(r.tenure()).isEqualTo(new TenureValues("A12345", null, null, null));
  }

  @Test
  void unknownLicence() {
    when(dao.licenceCount("ZZZ")).thenReturn(0);
    assertThat(keys(v.validate(1817L, "FTML", new TenureValues("ZZZ", null, null, null))))
        .containsExactly("results.web.usr.database.record.LicenceNotFound");
  }

  @Test
  void licenceAndBlockWithNoMarkGiveBothCpMessagesAndDropTheBlock() {
    TenureValues in = new TenureValues("A12345", null, "B9", null);
    when(cboa.resolveByBlock(in)).thenReturn(List.of());
    when(dao.licenceCount("A12345")).thenReturn(1);
    when(dao.timberMarkOf("A12345", null)).thenReturn(null);
    assertThat(keys(v.validate(1817L, "FTML", in))).containsExactly(
        "results.web.usr.database.record.LicenceCPNotFound", "results.web.usr.database.record.CPNoMark");
  }

  @Test
  void licenceAndBlockNotInCboaResolveCpAsASpaceAndNoBlock() {
    TenureValues in = new TenureValues("A12345", null, "B9", null);
    when(cboa.resolveByBlock(in)).thenReturn(List.of());
    when(dao.licenceCount("A12345")).thenReturn(1);
    when(dao.timberMarkOf("A12345", null)).thenReturn("TM1");
    TenureValidation.Result r = v.validate(null, "FTML", in);
    assertThat(r.ok()).isTrue();
    assertThat(r.tenure()).isEqualTo(new TenureValues("A12345", " ", null, "TM1"));
  }

  @Test
  void enteredMarkMustExistInHaulingAuthorityAndBelongToTheOpeningDistrict() {
    TenureValues in = new TenureValues("A12345", null, null, "XX1");
    when(dao.licenceCount("A12345")).thenReturn(1);
    when(dao.haulingAuthorityMarks("XX1")).thenReturn(List.of());
    assertThat(keys(v.validate(1817L, "FTML", in))).containsExactly("results.web.usr.database.record.badMark");

    when(dao.haulingAuthorityMarks("XX1")).thenReturn(List.of("XX1"));
    when(dao.markDistrict("XX1")).thenReturn(1900L);
    assertThat(keys(v.validate(1817L, "FTML", in)))
        .containsExactly("results.web.usr.database.record.MarkDistrict");

    // A NULL district on either side passes.
    when(dao.markDistrict("XX1")).thenReturn(null);
    assertThat(v.validate(1817L, "FTML", in).ok()).isTrue();
  }

  @Test
  void permitLookupUsesTheCboaPermitCursor() {
    TenureValues in = new TenureValues("A12345", "1", null, null);
    when(dao.cboaByPermit(in)).thenReturn(List.<String[]>of(new String[] {"A12345", "1", "TM1"}));
    TenureValidation.Result r = v.validate(null, "FTML", in);
    assertThat(r.tenure()).isEqualTo(new TenureValues("A12345", "1", null, "TM1"));
    verify(dao, never()).licenceCount(anyString());
  }

  @Test
  void tenureOnAnyOpeningForRESULTS302() {
    TenureValues t = new TenureValues("A1", " ", "B1", "TM1");
    when(dao.tenureOnAnyOpeningCount(t)).thenReturn(1);
    assertThat(v.tenureOnAnyOpening(t)).isTrue();
    when(dao.tenureOnAnyOpeningCount(t)).thenReturn(0);
    assertThat(v.tenureOnAnyOpening(t)).isFalse();
  }

  @Test
  void twoDistinctMarksForTheLicenceAndCpFailAsLegacyTooManyRows() {
    TenureValues in = new TenureValues("A12345", "1", null, null);
    when(dao.cboaByPermit(any())).thenReturn(List.of());
    when(dao.licenceCount("A12345")).thenReturn(1);
    when(dao.timberMarkOf("A12345", "1")).thenThrow(new IncorrectResultSizeDataAccessException(1, 2));
    assertThatThrownBy(() -> v.validate(null, "FTML", in)).isInstanceOf(IncorrectResultSizeDataAccessException.class);
  }
}
