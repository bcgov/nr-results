package ca.bc.gov.nrs.results.api.batch;

import java.util.List;
import java.util.Map;

/**
 * The e-mails of one district group (legacy {@code EmailByDistrict.generateEmail}, one loop iteration).
 *
 * @param orgUnitNo       the group key ({@code ORG_UNIT_NO}, first-seen order)
 * @param districtName    {@code DISTRICT_NAME} of the group's first row
 * @param districtEmail   {@code DISTRICT_EMAIL_ADDRESS} of the group's first row ("" when NULL)
 * @param regionEmail     {@code GET_REGION_EMAIL(ORG_UNIT_NO)} ("" when none)
 * @param overdueValues   {@code resultsEmailTemplate} values, or null when the group has no overdue item
 * @param submittedValues {@code batchDistrictAmendSubmitEmail} values, or null when it has no submitted amendment
 * @param auditEventIds   the SUB audit events behind the submitted amendments
 */
public record Batch601DistrictNotice(String orgUnitNo, String districtName, String districtEmail, String regionEmail,
    Map<String, String> overdueValues, Map<String, String> submittedValues, List<Long> auditEventIds) {

  public Batch601DistrictNotice {
    auditEventIds = auditEventIds == null ? List.of() : List.copyOf(auditEventIds);
  }
}
