package lk.gov.ciaboc.hrms.performance;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The scoring rules of one policy version (UMDPMM v1.1 and the increments/promotions note v1.0). All of it is data that
 * authorized officers change; nothing here is fixed in code except the formulas themselves.
 */
public record PolicyConfig(
        double workWeight, double behaviourWeight, double developmentWeight,
        double scoreCap, double demeritCap,
        List<Severity> severities, List<Rating> ratingScale, List<Band> bands,
        double incrementMinNepi, List<Double> cpiWeights, double cpiMinYearNepi, PriWeights priWeights) {

    public record Severity(String code, String name, double points) {}

    public record Rating(String label, double score) {}

    /** NEPI from min (inclusive) up to the next band's min. */
    public record Band(double min, String category, String recommendation) {}

    public record PriWeights(double career, double qualifications, double experience, double merit) {}

    public Band band(double nepi) {
        return bands.stream().sorted(Comparator.comparingDouble(Band::min).reversed()).filter(b -> nepi >= b.min()).findFirst()
                .orElse(new Band(0, "Not categorized", "Review the rating bands"));
    }

    public Severity severity(String code) {
        return severities.stream().filter(s -> s.code().equalsIgnoreCase(code)).findFirst().orElse(null);
    }

    public List<String> problems() {
        List<String> out = new ArrayList<>();
        if (workWeight < 0 || behaviourWeight < 0 || developmentWeight < 0) out.add("Component weights cannot be negative.");
        if (Math.abs(workWeight + behaviourWeight + developmentWeight - 100) > 0.001) {
            out.add("The work, behaviour and development weights must total 100.");
        }
        if (workWeight <= 0) out.add("Work performance must carry some weight.");
        if (scoreCap < 100 || scoreCap > 200) out.add("The score cap must be between 100 and 200.");
        if (demeritCap < 0 || demeritCap > 100) out.add("The demerit cap must be between 0 and 100.");
        if (severities == null || severities.isEmpty()) out.add("Define at least one demerit severity.");
        else {
            if (severities.stream().map(s -> s.code() == null ? "" : s.code().toUpperCase()).distinct().count() != severities.size()) {
                out.add("Each demerit severity needs its own code.");
            }
            if (severities.stream().anyMatch(s -> s.code() == null || s.code().isBlank() || s.name() == null || s.name().isBlank() || s.points() < 0)) {
                out.add("Each demerit severity needs a code, a name and points of 0 or more.");
            }
        }
        if (ratingScale == null || ratingScale.isEmpty()) out.add("Define the rating scale for behaviour and development.");
        else if (ratingScale.stream().anyMatch(r -> r.label() == null || r.label().isBlank() || r.score() < 0 || r.score() > 100)) {
            out.add("Each rating needs a label and a score from 0 to 100.");
        }
        if (bands == null || bands.isEmpty()) out.add("Define the NEPI categories.");
        else {
            if (bands.stream().noneMatch(b -> b.min() == 0)) out.add("One NEPI category must start at 0, so every score has a category.");
            if (bands.stream().anyMatch(b -> b.min() < 0 || b.min() > 100 || b.category() == null || b.category().isBlank())) {
                out.add("Each NEPI category needs a name and a lower limit from 0 to 100.");
            }
            if (bands.stream().map(Band::min).distinct().count() != bands.size()) out.add("Two NEPI categories have the same lower limit.");
        }
        if (incrementMinNepi < 0 || incrementMinNepi > 100) out.add("The increment threshold must be from 0 to 100.");
        if (cpiWeights == null || cpiWeights.isEmpty() || cpiWeights.stream().anyMatch(w -> w == null || w <= 0)) {
            out.add("Give a positive weight for each period counted in the Career Performance Index.");
        }
        if (cpiMinYearNepi < 0 || cpiMinYearNepi > 100) out.add("The minimum yearly NEPI for promotion must be from 0 to 100.");
        if (priWeights == null) out.add("Define the Promotion Readiness Index weights.");
        else if (Math.abs(priWeights.career() + priWeights.qualifications() + priWeights.experience() + priWeights.merit() - 100) > 0.001
                || priWeights.career() < 0 || priWeights.qualifications() < 0 || priWeights.experience() < 0 || priWeights.merit() < 0) {
            out.add("The Promotion Readiness Index weights must be 0 or more and total 100.");
        }
        return out;
    }
}
