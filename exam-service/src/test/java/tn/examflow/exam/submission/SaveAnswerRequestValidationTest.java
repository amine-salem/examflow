package tn.examflow.exam.submission;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The contract's {@code oneOf}: exactly one of {@code choiceIds} or {@code text}.
 *
 * <p>The interesting case is the empty array, which must be <b>valid</b>: the contract says it
 * means "no answer", and that is only expressible because a record distinguishes a missing field
 * (null) from an empty one.
 */
class SaveAnswerRequestValidationTest {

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

    private static boolean valid(SaveAnswerRequest request) {
        return validator.validate(request).isEmpty();
    }

    @Test
    @DisplayName("choiceIds alone is valid")
    void choicesOnly() {
        assertThat(valid(new SaveAnswerRequest(List.of(UUID.randomUUID()), null))).isTrue();
    }

    @Test
    @DisplayName("an empty choiceIds array is valid and means no answer")
    void emptyChoicesValid() {
        assertThat(valid(new SaveAnswerRequest(List.of(), null))).isTrue();
    }

    @Test
    @DisplayName("text alone is valid")
    void textOnly() {
        assertThat(valid(new SaveAnswerRequest(null, "service oriented architecture"))).isTrue();
    }

    @Test
    @DisplayName("both at once is rejected")
    void both() {
        assertThat(valid(new SaveAnswerRequest(List.of(), "x"))).isFalse();
    }

    @Test
    @DisplayName("neither is rejected")
    void neither() {
        assertThat(valid(new SaveAnswerRequest(null, null))).isFalse();
    }

    @Test
    @DisplayName("text is capped at 2000 characters")
    void textLength() {
        assertThat(valid(new SaveAnswerRequest(null, "x".repeat(2000)))).isTrue();
        assertThat(valid(new SaveAnswerRequest(null, "x".repeat(2001)))).isFalse();
    }
}
