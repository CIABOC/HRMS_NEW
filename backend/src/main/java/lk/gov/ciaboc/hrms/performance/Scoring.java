package lk.gov.ciaboc.hrms.performance;

import java.util.ArrayList;
import java.util.List;

/**
 * The calculation, kept free of storage so it can be checked against the worked examples of the concept notes.
 * Full precision is kept; rounding happens only on screen.
 */
public final class Scoring {

    private Scoring() {}

    public enum Measure { NUMBER, PERCENTAGE, TIMELINESS, MILESTONE, QUALITY }

    public enum Direction { HIGHER, LOWER }

    public record LineInput(Long id, String title, Direction direction, double target, double weight, Double cap, Double actual, boolean excluded) {}

    public record RatingInput(Long id, String name, String component, double weight, Double score) {}

    public record LineScore(Long id, String title, double target, Double actual, double weight, double effectiveWeight, Double score,
            Double points, boolean excluded) {}

    public record RatingScore(Long id, String name, double weight, double effectiveWeight, Double score, Double points) {}

    public record Component(String name, double policyWeight, double effectiveWeight, Double score, Double contribution) {}

    public record Result(List<LineScore> lines, List<RatingScore> behaviour, List<RatingScore> development, List<Component> components,
            Double gepi, double demeritsApproved, double demeritCap, double dmi, Double nepi, String category, String recommendation,
            boolean complete, List<String> missing) {}

    /** Higher is better: actual / target x 100. Lower is better: target / actual x 100. Capped (100 by default). */
    public static double lineScore(Direction direction, double target, double actual, double cap) {
        double raw;
        if (direction == Direction.HIGHER) raw = actual / target * 100;
        else raw = actual <= 0 ? cap : target / actual * 100;
        return Math.max(0, Math.min(cap, raw));
    }

    public static Result calculate(PolicyConfig policy, List<LineInput> lines, List<RatingInput> ratings, double approvedDemerits) {
        List<String> missing = new ArrayList<>();

        // Work performance: weighted average of the normalized line scores. Excluded lines (approved exceptions) drop
        // out and the other weights are scaled up, so missing evidence is never counted as zero.
        double used = lines.stream().filter(l -> !l.excluded()).mapToDouble(LineInput::weight).sum();
        List<LineScore> lineScores = new ArrayList<>();
        double workSum = 0;
        boolean workComplete = used > 0;
        for (LineInput l : lines) {
            double eff = l.excluded() || used <= 0 ? 0 : l.weight() * 100 / used;
            Double score = null;
            Double points = null;
            if (!l.excluded()) {
                if (l.actual() == null) {
                    workComplete = false;
                    missing.add("Actual achievement of " + l.title());
                } else {
                    score = lineScore(l.direction(), l.target(), l.actual(), l.cap() != null ? l.cap() : policy.scoreCap());
                    points = score * eff / 100;
                    workSum += points;
                }
            }
            lineScores.add(new LineScore(l.id(), l.title(), l.target(), l.actual(), l.weight(), eff, score, points, l.excluded()));
        }
        if (used <= 0) missing.add("At least one responsibility that is not excluded");

        List<RatingScore> behaviour = new ArrayList<>();
        Double behaviourScore = ratingComponent(ratings, "BEHAVIOUR", behaviour, missing);
        List<RatingScore> development = new ArrayList<>();
        Double developmentScore = ratingComponent(ratings, "DEVELOPMENT", development, missing);

        // A component the appraisal does not use gives its weight to the others in proportion.
        List<Component> components = new ArrayList<>();
        double weightUsed = policy.workWeight() + (behaviour.isEmpty() ? 0 : policy.behaviourWeight())
                + (development.isEmpty() ? 0 : policy.developmentWeight());
        Double work = workComplete ? workSum : null;
        components.add(component("Work performance", policy.workWeight(), weightUsed, work, true));
        components.add(component("Behaviour", policy.behaviourWeight(), weightUsed, behaviourScore, !behaviour.isEmpty()));
        components.add(component("Development", policy.developmentWeight(), weightUsed, developmentScore, !development.isEmpty()));

        boolean complete = missing.isEmpty();
        Double gepi = complete ? components.stream().filter(c -> c.contribution() != null).mapToDouble(Component::contribution).sum() : null;
        double dmi = Math.min(policy.demeritCap(), approvedDemerits);
        Double nepi = gepi == null ? null : Math.max(0, gepi - dmi);
        PolicyConfig.Band band = nepi == null ? null : policy.band(nepi);
        return new Result(lineScores, behaviour, development, components, gepi, approvedDemerits, policy.demeritCap(), dmi, nepi,
                band == null ? null : band.category(), band == null ? null : band.recommendation(), complete, missing);
    }

    private static Double ratingComponent(List<RatingInput> ratings, String component, List<RatingScore> out, List<String> missing) {
        List<RatingInput> list = ratings.stream().filter(r -> r.component().equals(component)).toList();
        double total = list.stream().mapToDouble(RatingInput::weight).sum();
        double sum = 0;
        boolean complete = true;
        for (RatingInput r : list) {
            double eff = r.weight() * 100 / total;
            Double points = r.score() == null ? null : r.score() * eff / 100;
            if (points == null) {
                complete = false;
                missing.add("Rating of " + r.name());
            } else {
                sum += points;
            }
            out.add(new RatingScore(r.id(), r.name(), r.weight(), eff, r.score(), points));
        }
        return list.isEmpty() || !complete ? null : sum;
    }

    private static Component component(String name, double policyWeight, double weightUsed, Double score, boolean used) {
        double eff = used && weightUsed > 0 ? policyWeight * 100 / weightUsed : 0;
        return new Component(name, policyWeight, eff, used ? score : null, used && score != null ? score * eff / 100 : null);
    }

    // ---- careers --------------------------------------------------------------------------------------------------------

    public record CpiPeriod(String period, double nepi, double weight, double contribution, boolean belowMinimum) {}

    public record Cpi(List<CpiPeriod> periods, Double cpi, Double simpleAverage, int periodsExpected, boolean allYearsSatisfactory, double minimum) {}

    /**
     * CPI = sum(Wi x Pi) / sum(Wi) over the latest approved periods, oldest first; the configured weights are matched from
     * the latest period backwards, so with fewer periods the latest weights are used and normalized.
     */
    public static Cpi cpi(List<String> periodNames, List<Double> nepis, List<Double> weights, double minimum) {
        int n = Math.min(nepis.size(), weights.size());
        List<CpiPeriod> rows = new ArrayList<>();
        double wSum = 0;
        double sum = 0;
        double plain = 0;
        boolean ok = true;
        for (int i = 0; i < n; i++) {
            int idx = nepis.size() - n + i;
            double w = weights.get(weights.size() - n + i);
            double p = nepis.get(idx);
            wSum += w;
            sum += w * p;
            plain += p;
            boolean below = p < minimum;
            if (below) ok = false;
            rows.add(new CpiPeriod(periodNames.get(idx), p, w, 0, below));
        }
        final double total = wSum;
        rows = rows.stream().map(r -> new CpiPeriod(r.period(), r.nepi(), r.weight() * 100 / total, r.weight() * r.nepi() / total, r.belowMinimum()))
                .toList();
        return new Cpi(rows, n == 0 ? null : sum / wSum, n == 0 ? null : plain / n, weights.size(), ok, minimum);
    }

    public record PriPart(String name, double weight, double score, double contribution) {}

    public record Pri(List<PriPart> parts, double pri) {}

    /** PRI = 0.50C + 0.20Q + 0.15E + 0.15M with the configured weights. Decision support only. */
    public static Pri pri(PolicyConfig.PriWeights w, double career, double qualifications, double experience, double merit) {
        List<PriPart> parts = List.of(
                new PriPart("Career performance (C)", w.career(), career, w.career() * career / 100),
                new PriPart("Qualifications and competencies (Q)", w.qualifications(), qualifications, w.qualifications() * qualifications / 100),
                new PriPart("Experience and service (E)", w.experience(), experience, w.experience() * experience / 100),
                new PriPart("Merit assessment (M)", w.merit(), merit, w.merit() * merit / 100));
        return new Pri(parts, parts.stream().mapToDouble(PriPart::contribution).sum());
    }
}
