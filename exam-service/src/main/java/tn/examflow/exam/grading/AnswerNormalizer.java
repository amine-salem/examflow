package tn.examflow.exam.grading;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Normalises a SHORT answer before comparing it (decision 7: "trimmed, lowercase, no accents,
 * single spaces").
 *
 * <p>No Spring, no state - a plain static helper, so it can be tested on its own.
 */
public final class AnswerNormalizer {

    /** Combining marks, i.e. what is left dangling after NFD splits "e" from its accent. */
    private static final Pattern COMBINING_MARKS = Pattern.compile("\\p{M}+");

    /** Any run of whitespace, including tabs, newlines and non-breaking spaces. */
    private static final Pattern WHITESPACE_RUN = Pattern.compile("\\s+");

    private AnswerNormalizer() {
    }

    /**
     * Lower-cases, strips accents and collapses whitespace.
     *
     * <p>{@code null} and blank both normalise to the empty string, which never equals an accepted
     * answer (those are validated non-blank), so an unanswered question scores zero rather than
     * matching by accident.
     *
     * <p>Two details that are easy to get wrong and are both pinned by tests:
     *
     * <ul>
     *   <li><b>{@code Locale.ROOT}.</b> A bare {@code toLowerCase()} uses the JVM's default
     *       locale, and on a Turkish one {@code "I"} lower-cases to {@code "ı"} rather than
     *       {@code "i"}. Grading would then depend on the machine the service runs on.</li>
     *   <li><b>NFD before stripping.</b> Decomposing first turns a precomposed {@code "é"} into
     *       {@code "e"} plus a combining acute, so removing the marks leaves {@code "e"}. Without
     *       the decomposition there is nothing separable to remove and the accent survives.</li>
     * </ul>
     */
    public static String normalize(String raw) {
        if (raw == null) {
            return "";
        }
        String decomposed = Normalizer.normalize(raw, Normalizer.Form.NFD);
        String withoutAccents = COMBINING_MARKS.matcher(decomposed).replaceAll("");
        String lowered = withoutAccents.toLowerCase(Locale.ROOT);
        return WHITESPACE_RUN.matcher(lowered).replaceAll(" ").trim();
    }
}
