package ca.bc.gov.nrs.results.api.opening.write;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneKeys;
import ca.bc.gov.nrs.results.api.security.ResultsAccessGuard;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

/** Optimistic locking (R7 fixed), audit columns, the key-changed guard (R16 fixed) and the write steps. */
class OpeningWriteTest {

  private static final UserContext USER = new UserContext("IDIR\\JSMITH", "RESULTS_UPDATE", true, 1817L, "D", "", "");

  private static final TombstoneKeys LOADED = new TombstoneKeys("1817", "00012345", "00", " 82A", "007", "1.2",
      "  12", "42", "LIC-1", "A12345", "1", "TM1", "B1");

  private static List<String> keys(Throwable e) {
    return ((BusinessRuleException) e).getViolations().stream().map(RuleViolation::key).toList();
  }

  // ---- LockedWrite / RevisionCheck ----

  @Test
  void lockedUpdateChecksAndBumpsTheRevisionAndStampsTheUser() {
    LockedWrite w = LockedWrite.update("the.cut_block_open_admin")
        .set("opening_gross_area", 12.5)
        .where("cut_block_open_admin_id", 7L)
        .revision(3)
        .by(USER);
    assertThat(w.sql()).isEqualTo("UPDATE the.cut_block_open_admin SET opening_gross_area = :v0,"
        + " update_userid = :updateUserid, update_timestamp = SYSDATE, revision_count = revision_count + 1"
        + " WHERE cut_block_open_admin_id = :w1 AND revision_count = :revisionCount");
    MapSqlParameterSource p = w.params();
    assertThat(p.getValue("updateUserid")).isEqualTo("IDIR\\JSMITH");
    assertThat(p.getValue("revisionCount")).isEqualTo(3L);
  }

  @Test
  void staleSaveIsAnErrorNotASilentNoOp() {
    NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    when(jdbc.update(anyString(), any(SqlParameterSource.class))).thenReturn(0);
    LockedWrite w = LockedWrite.update("the.opening").set("opening_status_code", "RET")
        .where("opening_id", 42L).revision(1).by(USER);
    assertThatThrownBy(() -> w.execute(jdbc))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.usr.database.record.modified2"));
  }

  @Test
  void oneRowPassesAndACustomConflictKeyCanBeUsed() {
    NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    when(jdbc.update(anyString(), any(SqlParameterSource.class))).thenReturn(1, 2);
    LockedWrite.delete("the.opening_attachment").where("opening_attachment_file_id", 5L).revision(2).execute(jdbc);
    LockedWrite twoRows = LockedWrite.delete("the.x").where("x_id", 5L).revision(2)
        .onConflict(RevisionCheck.modified("RESULTS_305_MULTI_TENURE", "REMOVE", "CUT_BLOCK_OPEN_ADMIN"));
    assertThatThrownBy(() -> twoRows.execute(jdbc)).satisfies(e -> {
      RuleViolation v = ((BusinessRuleException) e).getViolations().get(0);
      assertThat(v.key()).isEqualTo("results.web.usr.database.record.modified");
      assertThat(v.args()).containsExactly("RESULTS_305_MULTI_TENURE", "REMOVE", "CUT_BLOCK_OPEN_ADMIN");
    });
  }

  @Test
  void lockedDeleteSql() {
    assertThat(LockedWrite.delete("the.x").where("x_id", 1L).revision(4).sql())
        .isEqualTo("DELETE FROM the.x WHERE x_id = :w0 AND revision_count = :revisionCount");
  }

  @Test
  void identifiersAreValidated() {
    assertThatThrownBy(() -> LockedWrite.update("the.x; DROP TABLE y")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> LockedWrite.update("the.x").set("a", 1).sql()).isInstanceOf(IllegalStateException.class);
  }

  @Test
  void auditColumnsUseTheLegacyUserIdAndSysdate() {
    assertThat(AuditColumns.INSERT_VALUES).isEqualTo(":entryUserid, SYSDATE, :updateUserid, SYSDATE, 1");
    assertThat(AuditColumns.forInsert(USER).getValue("entryUserid")).isEqualTo("IDIR\\JSMITH");
    assertThat(AuditColumns.forUpdate(USER).getValue("updateUserid")).isEqualTo("IDIR\\JSMITH");
    assertThat(AuditColumns.UPDATE_SET).contains("revision_count = revision_count + 1");
  }

  // ---- KeyChangedGuard ----

  private static TombstoneKeys with(int index, String value) {
    List<String> v = new java.util.ArrayList<>(List.of(LOADED.orgUnitNo(), LOADED.clientNumber(),
        LOADED.clientLocnCode(), LOADED.openingNumber1(), LOADED.openingNumber2(), LOADED.openingNumber3(),
        LOADED.openingNumber4(), LOADED.openingId(), LOADED.licenseeOpeningId(), LOADED.forestFileId(),
        LOADED.cuttingPermitId(), LOADED.timberMark(), LOADED.cutBlockId()));
    v.set(index, value);
    return new TombstoneKeys(v.get(0), v.get(1), v.get(2), v.get(3), v.get(4), v.get(5), v.get(6), v.get(7),
        v.get(8), v.get(9), v.get(10), v.get(11), v.get(12));
  }

  @Test
  void unchangedKeysPass() {
    KeyChangedGuard.assertUnchanged(42L, new TombstoneKeyCheck(42L, LOADED, LOADED));
  }

  @Test
  void everyKeyIsComparedIncludingClientNumberAndOpeningPartOne() {
    for (int i = 0; i < 13; i++) {
      TombstoneKeyCheck check = new TombstoneKeyCheck(42L, LOADED, with(i, "CHANGED"));
      assertThat(KeyChangedGuard.changed(42L, check)).as("key %d", i).isTrue();
    }
  }

  @Test
  void aMissingCheckOrAnotherOpeningIsKeyChanged() {
    assertThatThrownBy(() -> KeyChangedGuard.assertUnchanged(42L, null))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.error.user.keychanged"));
    assertThat(KeyChangedGuard.changed(42L, new TombstoneKeyCheck(43L, LOADED, LOADED))).isTrue();
    assertThat(KeyChangedGuard.changed(43L, new TombstoneKeyCheck(43L, LOADED, LOADED))).isTrue();
  }

  @Test
  void rawValuesAreCompared() {
    // Legacy compared the posted values unformatted: "7" is not "007".
    assertThat(KeyChangedGuard.changed(42L, new TombstoneKeyCheck(42L, LOADED, with(4, "7")))).isTrue();
  }

  // ---- OpeningWriteSupport ----

  @Test
  void beginTestsKeysBeforeTheWriteFence() {
    ResultsAccessGuard guard = mock(ResultsAccessGuard.class);
    NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    OpeningWriteSupport writes = new OpeningWriteSupport(guard, jdbc);
    assertThatThrownBy(() -> writes.begin(42L, new TombstoneKeyCheck(42L, LOADED, with(1, "00099999")), USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.error.user.keychanged"));
    verifyNoInteractions(guard, jdbc);
  }

  @Test
  void beginEnforcesUserCanUpdateOpeningThenReadsStatus() {
    ResultsAccessGuard guard = mock(ResultsAccessGuard.class);
    NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    OpeningWriteSupport writes = new OpeningWriteSupport(guard, jdbc);
    TombstoneKeyCheck ok = new TombstoneKeyCheck(42L, LOADED, LOADED);

    doThrow(new BusinessRuleException(RuleViolation.error("results.error.opening.licensee")))
        .when(guard).assertCanUpdateOpening(anyLong(), any());
    assertThatThrownBy(() -> writes.begin(42L, ok, USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.error.opening.licensee"));

    org.mockito.Mockito.reset(guard);
    when(jdbc.queryForList(anyString(), any(SqlParameterSource.class)))
        .thenReturn(List.of(Map.of("OPENING_STATUS_CODE", "APP", "REVISION_COUNT", 3)));
    OpeningWriteSupport.OpeningWriteContext ctx = writes.begin(42L, ok, USER);
    assertThat(ctx.openingStatusCode()).isEqualTo("APP");
    assertThat(ctx.openingRevisionCount()).isEqualTo(3L);
    verify(guard).assertCanUpdateOpening(42L, USER);
  }

  @Test
  void beginOnADeletedOpeningIsRecordModified() {
    NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    when(jdbc.queryForList(anyString(), any(SqlParameterSource.class))).thenReturn(List.of());
    OpeningWriteSupport writes = new OpeningWriteSupport(mock(ResultsAccessGuard.class), jdbc);
    assertThatThrownBy(() -> writes.begin(42L, new TombstoneKeyCheck(42L, LOADED, LOADED), USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.usr.database.record.modified2"));
  }

  @Test
  void touchOpeningIsUpdateAuditInfo() {
    NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    when(jdbc.update(anyString(), any(SqlParameterSource.class))).thenReturn(0);
    OpeningWriteSupport writes = new OpeningWriteSupport(mock(ResultsAccessGuard.class), jdbc);
    assertThatThrownBy(() -> writes.touchOpening(42L, 3L, USER)).satisfies(e -> {
      RuleViolation v = ((BusinessRuleException) e).getViolations().get(0);
      assertThat(v.key()).isEqualTo("results.web.usr.database.record.modified");
      assertThat(v.args()).containsExactly("RESULTS_OPENING", "UPDATE_AUDIT_INFO", "OPENING");
    });
    verify(jdbc).update(eq("UPDATE the.opening SET update_userid = :updateUserid, update_timestamp = SYSDATE,"
        + " revision_count = revision_count + 1 WHERE opening_id = :w0 AND revision_count = :revisionCount"),
        any(SqlParameterSource.class));
  }

  @Test
  void touchOpeningWithStatusTellsAStatusChangeApart() {
    NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    when(jdbc.update(anyString(), any(SqlParameterSource.class))).thenReturn(0);
    when(jdbc.queryForList(anyString(), any(SqlParameterSource.class), eq(String.class)))
        .thenReturn(List.of("FG"), List.of("APP"));
    OpeningWriteSupport writes = new OpeningWriteSupport(mock(ResultsAccessGuard.class), jdbc);
    assertThatThrownBy(() -> writes.touchOpening(42L, 3L, "APP", USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.usr.database.opening.status.changed"));
    assertThatThrownBy(() -> writes.touchOpening(42L, 3L, "APP", USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.usr.database.record.modified"));
  }
}
