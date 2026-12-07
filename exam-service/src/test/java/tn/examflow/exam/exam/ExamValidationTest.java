package tn.examflow.exam.exam;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * The 400 rules, driven through a real {@link Validator}.
 *
 * <p>A programmatic validator rather than a Spring context: it still exercises the actual
 * annotation wiring - {@code @Valid} on the nested list, {@code @Size} skipping null, the
 * class-level constraints firing - without starting anything.
 */
class ExamValidationTest {

    private static final Instant OPENS = Instant.parse("2026-12-07T09:00:00Z");
    private static final Instant CLOSES = Instant.parse("2026-12-07T12:00:00Z");

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void startValidator() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void closeValidator() {
        factory.close();
    }

    private static Set<String> violatedPaths(Object candidate) {
        return validator.validate(candidate).stream()
                .map(ConstraintViolation::getPropertyPath)
                .map(Object::toString)
                .collect(Collectors.toSet());
    }

    private static CreateExamRequest exam(Instant opensAt, Instant closesAt) {
        return new CreateExamRequest("SOA mid-term", "SOA101", opensAt, closesAt, 90);
    }

    @Nested
    @DisplayName("CreateExamRequest")
    class Exam {

        @Test
        @DisplayName("a well-formed request passes")
        void valid() {
            assertThat(violatedPaths(exam(OPENS, CLOSES))).isEmpty();
        }

        @Test
        @DisplayName("opensAt after closesAt is rejected, and names closesAt")
        void reversedWindow() {
            assertThat(violatedPaths(exam(CLOSES, OPENS))).containsExactly("closesAt");
        }

        @Test
        @DisplayName("an instantaneous window is rejected")
        void sameInstant() {
            assertThat(violatedPaths(exam(OPENS, OPENS))).containsExactly("closesAt");
        }

        @Test
        @DisplayName("a missing date reports only @NotNull, with no NPE from the window check")
        void missingDate() {
            // A cross-field validator that throws on a null field would turn this 400 into a 500.
            assertThat(violatedPaths(exam(null, CLOSES))).containsExactly("opensAt");
            assertThat(violatedPaths(exam(OPENS, null))).containsExactly("closesAt");
        }

        @Test
        @DisplayName("a blank or over-long title is rejected")
        void title() {
            assertThat(violatedPaths(new CreateExamRequest("  ", "SOA101", OPENS, CLOSES, 90)))
                    .contains("title");
            assertThat(violatedPaths(new CreateExamRequest("x".repeat(201), "SOA101", OPENS,
                    CLOSES, 90))).contains("title");
            assertThat(violatedPaths(new CreateExamRequest("x".repeat(200), "SOA101", OPENS,
                    CLOSES, 90))).isEmpty();
        }

        @Test
        @DisplayName("courseCode is required and capped at 32")
        void courseCode() {
            assertThat(violatedPaths(new CreateExamRequest("t", "", OPENS, CLOSES, 90)))
                    .contains("courseCode");
            assertThat(violatedPaths(new CreateExamRequest("t", "x".repeat(33), OPENS, CLOSES, 90)))
                    .contains("courseCode");
        }

        @Test
        @DisplayName("durationMinutes must be between 1 and 480")
        void duration() {
            assertThat(violatedPaths(new CreateExamRequest("t", "SOA101", OPENS, CLOSES, 0)))
                    .contains("durationMinutes");
            assertThat(violatedPaths(new CreateExamRequest("t", "SOA101", OPENS, CLOSES, 481)))
                    .contains("durationMinutes");
            assertThat(violatedPaths(new CreateExamRequest("t", "SOA101", OPENS, CLOSES, 1)))
                    .isEmpty();
            assertThat(violatedPaths(new CreateExamRequest("t", "SOA101", OPENS, CLOSES, 480)))
                    .isEmpty();
        }

        @Test
        @DisplayName("a missing durationMinutes is caught, because the field is boxed")
        void missingDuration() {
            // With an int it would silently deserialise to 0 and @NotNull could never fire.
            assertThat(violatedPaths(new CreateExamRequest("t", "SOA101", OPENS, CLOSES, null)))
                    .contains("durationMinutes");
        }
    }

    @Nested
    @DisplayName("CreateQuestionRequest shape rules (decision 7)")
    class QuestionShape {

        private static CreateQuestionRequest question(QuestionType type,
                                                      List<ChoiceRequest> choices,
                                                      List<String> accepted) {
            return new CreateQuestionRequest(type, "Which of these is a goal of SOA?", 2.0,
                    choices, accepted);
        }

        private static final List<ChoiceRequest> TWO_WITH_ONE_CORRECT = List.of(
                new ChoiceRequest("Loose coupling", true),
                new ChoiceRequest("Tight coupling", false));

        @Test
        @DisplayName("a valid QCM passes")
        void validQcm() {
            assertThat(violatedPaths(
                    question(QuestionType.QCM_SINGLE, TWO_WITH_ONE_CORRECT, null))).isEmpty();
        }

        @Test
        @DisplayName("a valid SHORT passes")
        void validShort() {
            assertThat(violatedPaths(question(QuestionType.SHORT, null, List.of("soa"))))
                    .isEmpty();
        }

        @Test
        @DisplayName("a QCM with fewer than 2 choices is rejected")
        void tooFewChoices() {
            assertThat(violatedPaths(question(QuestionType.QCM_SINGLE,
                    List.of(new ChoiceRequest("Only one", true)), null))).contains("choices");
        }

        @Test
        @DisplayName("a QCM with no correct choice is rejected")
        void noCorrectChoice() {
            assertThat(violatedPaths(question(QuestionType.QCM_MULTI, List.of(
                    new ChoiceRequest("a", false),
                    new ChoiceRequest("b", false)), null))).contains("choices");
        }

        @Test
        @DisplayName("a QCM carrying accepted answers is rejected")
        void qcmWithAcceptedAnswers() {
            assertThat(violatedPaths(question(QuestionType.QCM_SINGLE, TWO_WITH_ONE_CORRECT,
                    List.of("soa")))).contains("acceptedAnswers");
        }

        @Test
        @DisplayName("a SHORT with no accepted answer is rejected")
        void shortWithoutAnswers() {
            assertThat(violatedPaths(question(QuestionType.SHORT, null, null)))
                    .contains("acceptedAnswers");
        }

        @Test
        @DisplayName("a SHORT carrying choices is rejected")
        void shortWithChoices() {
            assertThat(violatedPaths(question(QuestionType.SHORT, TWO_WITH_ONE_CORRECT,
                    List.of("soa")))).contains("choices");
        }

        @Test
        @DisplayName("QCM_MULTI accepts more than one correct choice")
        void multiWithTwoCorrect() {
            assertThat(violatedPaths(question(QuestionType.QCM_MULTI, List.of(
                    new ChoiceRequest("a", true),
                    new ChoiceRequest("b", true)), null))).isEmpty();
        }

        @Test
        @DisplayName("a missing type reports only @NotNull, with no NPE from the shape check")
        void missingType() {
            assertThat(violatedPaths(question(null, TWO_WITH_ONE_CORRECT, null)))
                    .containsExactly("type");
        }

        @Test
        @DisplayName("points must be present and strictly positive")
        void points() {
            assertThat(violatedPaths(new CreateQuestionRequest(QuestionType.QCM_SINGLE, "t", 0.0,
                    TWO_WITH_ONE_CORRECT, null))).contains("points");
            assertThat(violatedPaths(new CreateQuestionRequest(QuestionType.QCM_SINGLE, "t", -1.0,
                    TWO_WITH_ONE_CORRECT, null))).contains("points");
            assertThat(violatedPaths(new CreateQuestionRequest(QuestionType.QCM_SINGLE, "t", null,
                    TWO_WITH_ONE_CORRECT, null))).contains("points");
        }

        @Test
        @DisplayName("a nested choice is validated, which proves @Valid is present")
        void nestedChoiceValidated() {
            assertThat(violatedPaths(question(QuestionType.QCM_SINGLE, List.of(
                    new ChoiceRequest("  ", true),
                    new ChoiceRequest("b", false)), null)))
                    .anyMatch(path -> path.startsWith("choices["));
        }

        @Test
        @DisplayName("a nested choice with a null correct flag is rejected")
        void nestedCorrectRequired() {
            assertThat(violatedPaths(question(QuestionType.QCM_SINGLE, List.of(
                    new ChoiceRequest("a", null),
                    new ChoiceRequest("b", false)), null)))
                    .anyMatch(path -> path.contains("correct"));
        }
    }
}
