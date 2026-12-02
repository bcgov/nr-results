package ca.bc.gov.nrs.results.api.opening.activity.maintain;

import java.util.ArrayList;
import java.util.List;

/** Builders for RESULTS317 requests and loaded activities (tests only). */
final class Act317Fixtures {

  private Act317Fixtures() {}

  /** A mutable Save request; every field "" unless set. */
  static final class SaveBuilder {
    Long revisionCount;
    String newActivityType = "";
    String licenseeId = "";
    String base = "";
    String technique = "";
    String method = "";
    String obj1 = "";
    String obj2 = "";
    String obj3 = "";
    String fund = "";
    String plannedDate = "";
    String plannedAmount = "";
    String plannedCost = "";
    String completionDate = "";
    String treatmentAmount = "";
    String actualCost = "";
    String fia = "";
    String projectId = "";
    String targetPreparedSpots = "";
    String totalStemsPerHa = "";
    String stemsToPrune = "";
    String pruneHeight = "";
    String pruningMinCrownPct = "";
    String minAcceptableDensity = "";
    String interTreeTarget = "";
    String interTreeMin = "";
    String interTreeVariation = "";
    String maxTreesPerPlot = "";
    String maxTreesPerHa = "";
    String surveyNumPlots = "";
    String surveyMinPlots = "";
    final List<Act317Requests.StockRow> rows = new ArrayList<>();

    SaveBuilder row(String species, String planted, String beyond, String cbst, String request, String lot,
        String bid) {
      rows.add(new Act317Requests.StockRow(species, planted, beyond, cbst, request, lot, bid));
      return this;
    }

    Act317Requests.Save build() {
      return new Act317Requests.Save(null, revisionCount, newActivityType, licenseeId, base, technique, method, obj1,
          obj2, obj3, fund, plannedDate, plannedAmount, plannedCost, completionDate, treatmentAmount, actualCost, fia,
          projectId, targetPreparedSpots, totalStemsPerHa, stemsToPrune, pruneHeight, pruningMinCrownPct,
          minAcceptableDensity, interTreeTarget, interTreeMin, interTreeVariation, maxTreesPerPlot, maxTreesPerHa,
          surveyNumPlots, surveyMinPlots, List.copyOf(rows));
    }

    Act317Form form() {
      return Act317Form.of(build(), null, true);
    }
  }

  /** A valid planned SU activity. */
  static SaveBuilder planned() {
    SaveBuilder b = new SaveBuilder();
    b.newActivityType = "PLANNED";
    b.base = "SU";
    b.plannedDate = "2026-05-01";
    b.plannedAmount = "10.5";
    return b;
  }

  /** A loaded activity (GET) with the given id, base, results indicator and planned values. */
  static Act317Views.Activity loaded(Long id, String base, String resultsInd, String plannedDate,
      String plannedAmount, String plannedCost, String projectId) {
    return new Act317Views.Activity(id, "", projectId, base, "", "", "", "", "", "", "", plannedDate, resultsInd, "",
        plannedCost, "", plannedAmount, "HA", "", "", "N", "N", "", "", "", "", "", "", "", "", "", "", "", "", "",
        3L, List.of());
  }
}
