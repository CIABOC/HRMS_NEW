package lk.gov.ciaboc.hrms.performance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.List;
import org.junit.jupiter.api.Test;

/** The worked examples of the UMDPMM concept note v1.1 and the increments and promotions concept note v1.0. */
class ScoringTest {

    static PolicyConfig policy() {
        return new PolicyConfig(80, 15, 5, 100, 20,
                List.of(new PolicyConfig.Severity("MINOR", "Minor", 0.5), new PolicyConfig.Severity("MODERATE", "Moderate", 1),
                        new PolicyConfig.Severity("SIGNIFICANT", "Significant", 2), new PolicyConfig.Severity("MAJOR", "Major", 5),
                        new PolicyConfig.Severity("CRITICAL", "Critical", 10)),
                List.of(new PolicyConfig.Rating("Excellent", 100), new PolicyConfig.Rating("Good", 75)),
                List.of(new PolicyConfig.Band(90, "Outstanding", "Eligible"), new PolicyConfig.Band(80, "Very Good", "Eligible"),
                        new PolicyConfig.Band(70, "Good", "Eligible"), new PolicyConfig.Band(60, "Satisfactory", "Eligible"),
                        new PolicyConfig.Band(50, "Needs Improvement", "Review"), new PolicyConfig.Band(0, "Unsatisfactory", "Review")),
                60, List.of(10d, 15d, 20d, 25d, 30d), 60, new PolicyConfig.PriWeights(50, 20, 15, 15));
    }

    static Scoring.LineInput line(String title, double target, double actual, double weight) {
        return new Scoring.LineInput(null, title, Scoring.Direction.HIGHER, target, weight, null, actual, false);
    }

    static List<Scoring.LineInput> legalOfficer() {
        return List.of(line("Preliminary investigation advice", 10, 9, 20), line("Investigation advice", 20, 15, 25),
                line("Case filing", 10, 8, 25), line("Legal research", 100, 90, 10), line("Documentation quality", 100, 95, 15),
                line("Other duties", 100, 80, 5));
    }

    @Test
    void legalOfficerWorkScoreIs84() {
        Scoring.Result r = Scoring.calculate(policy(), legalOfficer(), List.of(), 0);
        double[] expected = {18.0, 18.75, 20.0, 9.0, 14.25, 4.0};
        for (int i = 0; i < expected.length; i++) assertThat(r.lines().get(i).points()).isCloseTo(expected[i], within(1e-9));
        assertThat(r.components().get(0).score()).isCloseTo(84.0, within(1e-9));
    }

    @Test
    void grossNetAndCategoryFollowTheExample() {
        // Behaviour 86.25 (four ratings averaging 86.25) and development 90, demerits 1 + 2 + 0.5.
        List<Scoring.RatingInput> ratings = List.of(
                new Scoring.RatingInput(1L, "Integrity", "BEHAVIOUR", 25, 100d), new Scoring.RatingInput(2L, "Teamwork", "BEHAVIOUR", 25, 75d),
                new Scoring.RatingInput(3L, "Discipline", "BEHAVIOUR", 25, 90d), new Scoring.RatingInput(4L, "Service", "BEHAVIOUR", 25, 80d),
                new Scoring.RatingInput(5L, "Learning", "DEVELOPMENT", 100, 90d));
        Scoring.Result r = Scoring.calculate(policy(), legalOfficer(), ratings, 1 + 2 + 0.5);
        assertThat(r.complete()).isTrue();
        // 67.2 + 12.9375 + 4.5 = 84.6375, shown as 84.64; full precision is kept until display.
        assertThat(r.gepi()).isCloseTo(84.6375, within(1e-9));
        assertThat(r.dmi()).isEqualTo(3.5);
        assertThat(r.nepi()).isCloseTo(81.1375, within(1e-9));
        assertThat(r.category()).isEqualTo("Very Good");
    }

    @Test
    void demeritsAreCappedAndNetNeverNegative() {
        Scoring.Result r = Scoring.calculate(policy(), List.of(line("Only", 10, 1, 100)), List.of(), 35);
        assertThat(r.dmi()).isEqualTo(20);
        assertThat(r.nepi()).isEqualTo(0);
    }

    @Test
    void lowerIsBetterAndCap() {
        assertThat(Scoring.lineScore(Scoring.Direction.LOWER, 5, 10, 100)).isEqualTo(50);
        assertThat(Scoring.lineScore(Scoring.Direction.LOWER, 5, 0, 100)).isEqualTo(100);
        assertThat(Scoring.lineScore(Scoring.Direction.HIGHER, 10, 15, 100)).isEqualTo(100);
        assertThat(Scoring.lineScore(Scoring.Direction.HIGHER, 10, 15, 120)).isEqualTo(120);
    }

    @Test
    void missingEvidenceIsNotZeroButExcludedLinesRescale() {
        List<Scoring.LineInput> lines = List.of(line("A", 10, 9, 50),
                new Scoring.LineInput(null, "B", Scoring.Direction.HIGHER, 10, 50, null, null, true));
        Scoring.Result r = Scoring.calculate(policy(), lines, List.of(), 0);
        assertThat(r.nepi()).isCloseTo(90, within(1e-9));

        Scoring.Result incomplete = Scoring.calculate(policy(), List.of(line("A", 10, 9, 50),
                new Scoring.LineInput(null, "B", Scoring.Direction.HIGHER, 10, 50, null, null, false)), List.of(), 0);
        assertThat(incomplete.complete()).isFalse();
        assertThat(incomplete.nepi()).isNull();
        assertThat(incomplete.missing()).containsExactly("Actual achievement of B");
    }

    @Test
    void incrementExample() {
        // Gross 89, demerits 5: NEPI 84, at or above the threshold of 60, so performance is satisfied.
        Scoring.Result r = Scoring.calculate(policy(), List.of(line("Work", 100, 89, 100)),
                List.of(new Scoring.RatingInput(1L, "B", "BEHAVIOUR", 1, 89d), new Scoring.RatingInput(2L, "D", "DEVELOPMENT", 1, 89d)), 5);
        assertThat(r.nepi()).isCloseTo(84, within(1e-9));
        assertThat(r.nepi() >= policy().incrementMinNepi()).isTrue();
        assertThat(85_000 + 2_400).isEqualTo(87_400);
    }

    @Test
    void careerPerformanceIndex() {
        Scoring.Cpi cpi = Scoring.cpi(List.of("Y1", "Y2", "Y3", "Y4", "Y5"), List.of(72d, 78d, 82d, 87d, 92d), policy().cpiWeights(), 60);
        assertThat(cpi.cpi()).isCloseTo(84.65, within(1e-9));
        assertThat(cpi.simpleAverage()).isCloseTo(82.20, within(1e-9));
        double[] parts = {7.2, 11.7, 16.4, 21.75, 27.6};
        for (int i = 0; i < parts.length; i++) assertThat(cpi.periods().get(i).contribution()).isCloseTo(parts[i], within(1e-9));
        assertThat(cpi.allYearsSatisfactory()).isTrue();

        Scoring.Cpi partial = Scoring.cpi(List.of("Y4", "Y5"), List.of(87d, 55d), policy().cpiWeights(), 60);
        assertThat(partial.cpi()).isCloseTo((25 * 87 + 30 * 55) / 55.0, within(1e-9));
        assertThat(partial.allYearsSatisfactory()).isFalse();
    }

    @Test
    void promotionReadinessIndex() {
        Scoring.Pri pri = Scoring.pri(policy().priWeights(), 84.65, 90, 80, 85);
        assertThat(pri.pri()).isCloseTo(85.075, within(1e-9));
        assertThat(Math.round(pri.pri() * 100) / 100.0).isEqualTo(85.08);
    }

    @Test
    void illustrativePolicyIsValid() {
        assertThat(policy().problems()).isEmpty();
        assertThat(policy().band(59.99).category()).isEqualTo("Needs Improvement");
        assertThat(policy().band(60).category()).isEqualTo("Satisfactory");
    }
}
