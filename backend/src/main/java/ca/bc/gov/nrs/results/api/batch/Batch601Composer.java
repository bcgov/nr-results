package ca.bc.gov.nrs.results.api.batch;

import ca.bc.gov.nrs.results.api.notification.MailNotifier;
import ca.bc.gov.nrs.results.api.notification.MailRecipients;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Legacy {@code batch/EmailByDistrict}: groups the cursor rows by {@code ORG_UNIT_NO} in first-seen order
 * (amalgamations, amendments, relief applications, regimes, then submitted amendments, as its constructor
 * sorted them) and builds each district's two e-mails. Spec: docs/legacy/business-rules-java.md "B3".
 *
 * <ul>
 *   <li>District name and address come from the group's <b>first</b> row; the region address is
 *   {@code GET_REGION_EMAIL(ORG_UNIT_NO)} ({@link MailRecipients#regionEmail}).</li>
 *   <li>Overdue item: {@code "<LABEL>id\nSubmitted By: x\nSubmitted Date: d\nDays Overdue: n\n"}.</li>
 *   <li>Submitted amendment: {@code "\n\nOpening ID: id\nSubmitted By: x\nSubmitted Date: d\nLink:\n<link>"}; the
 *   link is this app's RESULTS610 history route ({@link MailNotifier#openingHistoryLink}) instead of legacy
 *   {@code batch.email.results.url?...results610EventTrackHistAction.do...}.</li>
 *   <li>A blank or NULL submitter reads {@code "Information is Not Available"}.</li>
 * </ul>
 * Legacy rendered a NULL value as the text {@code "null"} (e.g. {@code "cc: null"} with no region profile);
 * here it is "" (docs/batch.md).
 */
@Component
public class Batch601Composer {

  static final String NOT_AVAILABLE = "Information is Not Available";

  private final MailRecipients recipients;
  private final MailNotifier notifier;

  public Batch601Composer(MailRecipients recipients, MailNotifier notifier) {
    this.recipients = recipients;
    this.notifier = notifier;
  }

  /** Groups the lists (in legacy order) and composes each district's e-mails, in first-seen order. */
  public List<Batch601DistrictNotice> compose(List<Batch601Item> amalgamations, List<Batch601Item> amendments,
      List<Batch601Item> reliefApplications, List<Batch601Item> regimes, List<Batch601Item> submittedAmendments) {
    Map<String, List<Batch601Item>> groups = group(List.of(amalgamations, amendments, reliefApplications, regimes,
        submittedAmendments));
    List<Batch601DistrictNotice> out = new ArrayList<>();
    groups.forEach((orgUnitNo, items) -> out.add(notice(orgUnitNo, items)));
    return out;
  }

  /** {@code sortOpenings/sortAmendments/...}: one group per {@code ORG_UNIT_NO}, keys in first-seen order. */
  static Map<String, List<Batch601Item>> group(List<List<Batch601Item>> lists) {
    Map<String, List<Batch601Item>> groups = new LinkedHashMap<>();
    for (List<Batch601Item> list : lists) {
      if (list == null) continue;
      for (Batch601Item item : list) {
        groups.computeIfAbsent(item.orgUnitNo(), k -> new ArrayList<>()).add(item);
      }
    }
    return groups;
  }

  Batch601DistrictNotice notice(String orgUnitNo, List<Batch601Item> items) {
    Batch601Item first = items.get(0);
    String districtName = nz(first.districtName());
    String districtEmail = nz(first.districtEmail());
    String regionEmail = orgUnitNo == null ? "" : nz(recipients.regionEmail(parse(orgUnitNo)));

    Map<Batch601ItemType, StringBuilder> text = new LinkedHashMap<>();
    for (Batch601ItemType t : Batch601ItemType.values()) text.put(t, new StringBuilder());
    boolean sendOverdue = false;
    boolean sendSubmitted = false;
    List<Long> eventIds = new ArrayList<>();
    for (Batch601Item item : items) {
      String submittedBy = item.submitterName() == null || item.submitterName().isEmpty()
          ? NOT_AVAILABLE : item.submitterName();
      StringBuilder sb = text.get(item.type());
      if (item.type().overdue()) {
        sendOverdue = true;
        sb.append(item.type().label()).append(nz(item.id())).append('\n')
            .append("Submitted By: ").append(submittedBy).append('\n')
            .append("Submitted Date: ").append(nz(item.submittedDate())).append('\n')
            .append("Days Overdue: ").append(nz(item.daysOverdue())).append('\n');
      } else {
        sendSubmitted = true;
        sb.append("\n\n")
            .append(item.type().label()).append(nz(item.id())).append('\n')
            .append("Submitted By: ").append(submittedBy).append('\n')
            .append("Submitted Date: ").append(nz(item.submittedDate())).append('\n')
            .append("Link:\n")
            .append(notifier.openingHistoryLink(nz(item.id())));
        for (Long id : item.auditEventIds()) {
          if (!eventIds.contains(id)) eventIds.add(id);
        }
      }
    }

    Map<String, String> overdue = null;
    if (sendOverdue) {
      overdue = new LinkedHashMap<>();
      overdue.put("DISTRICT_EMAIL", districtEmail);
      overdue.put("REGION_EMAIL", regionEmail);
      overdue.put("DISTRICT_NAME", districtName);
      for (Batch601ItemType t : Batch601ItemType.values()) {
        if (t.overdue()) overdue.put(t.placeholder(), text.get(t).toString());
      }
    }
    Map<String, String> submitted = null;
    if (sendSubmitted) {
      submitted = new LinkedHashMap<>();
      submitted.put("DISTRICT_EMAIL", districtEmail);
      submitted.put("REGION_EMAIL", regionEmail);
      submitted.put("DISTRICT_NAME", districtName);
      submitted.put(Batch601ItemType.SUBMITTED_AMENDMENTS.placeholder(),
          text.get(Batch601ItemType.SUBMITTED_AMENDMENTS).toString());
    }
    return new Batch601DistrictNotice(orgUnitNo, districtName, districtEmail, regionEmail, overdue, submitted,
        eventIds);
  }

  private static Long parse(String orgUnitNo) {
    try {
      return Long.valueOf(orgUnitNo.trim());
    } catch (NumberFormatException e) {
      return null;
    }
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }
}
