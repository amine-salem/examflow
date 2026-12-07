package tn.examflow.exam.grading;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Decision 7's normalisation: trimmed, lowercase, no accents, single spaces.
 *
 * <p>Worth testing on its own because it decides whether a correct answer scores, and two of the
 * rules below are locale and Unicode traps rather than logic.
 */
class AnswerNormalizerTest {

    @Test
    @DisplayName("trims and collapses whitespace")
    void collapsesWhitespace() {
        assertThat(AnswerNormalizer.normalize("  loose   coupling  ")).isEqualTo("loose coupling");
        assertThat(AnswerNormalizer.normalize("loose\tcoupling")).isEqualTo("loose coupling");
        assertThat(AnswerNormalizer.normalize("loose\ncoupling")).isEqualTo("loose coupling");
    }

    @Test
    @DisplayName("lowercases")
    void lowercases() {
        assertThat(AnswerNormalizer.normalize("Loose Coupling")).isEqualTo("loose coupling");
    }

    @Test
    @DisplayName("strips accents, precomposed or decomposed")
    void stripsAccents() {
        assertThat(AnswerNormalizer.normalize("Décomposé")).isEqualTo("decompose");
        // The same text written with a combining acute instead of a precomposed character.
        assertThat(AnswerNormalizer.normalize("Décomposé")).isEqualTo("decompose");
        assertThat(AnswerNormalizer.normalize("à côté")).isEqualTo("a cote");
    }

    @Test
    @DisplayName("lowercases with Locale.ROOT, so grading does not depend on the JVM locale")
    void usesRootLocale() {
        // A bare toLowerCase() maps "I" to the dotless "ı" on a Turkish-locale JVM, which would
        // make a correct answer score differently depending on the machine.
        assertThat(AnswerNormalizer.normalize("I")).isEqualTo("i");
        assertThat(AnswerNormalizer.normalize("TITLE")).isEqualTo("title");
    }

    @Test
    @DisplayName("null and blank both become empty, which never matches an accepted answer")
    void nullAndBlank() {
        assertThat(AnswerNormalizer.normalize(null)).isEmpty();
        assertThat(AnswerNormalizer.normalize("   ")).isEmpty();
    }

    @Test
    @DisplayName("leaves an already normal string alone")
    void idempotent() {
        assertThat(AnswerNormalizer.normalize("loose coupling")).isEqualTo("loose coupling");
    }
}
