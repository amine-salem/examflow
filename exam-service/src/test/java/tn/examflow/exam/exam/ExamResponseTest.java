package tn.examflow.exam.exam;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The closest a unit test gets to the section 10 checklist line "correct answers never appear in
 * GET /exams/{id}" and demo check 14.
 *
 * <p>Jackson is built here by hand rather than taken from a Spring context, so this stays a plain
 * unit test. The limitation is worth stating: it proves the response <i>types</i> cannot carry an
 * answer key, not that Boot's configured {@code ObjectMapper} behaves identically. The end-to-end
 * check stays a manual request.
 */
class ExamResponseTest {

    private static final Instant OPENS = Instant.parse("2026-12-07T09:00:00Z");
    private static final Instant CLOSES = Instant.parse("2026-12-07T12:00:00Z");

    private final JsonMapper mapper = JsonMapper.builder()
            .addModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .serializationInclusion(JsonInclude.Include.ALWAYS)
            .build();

    private static Exam examWithKeys() {
        Exam exam = new Exam("SOA mid-term", "SOA101", OPENS, CLOSES, 90);

        Question qcm = new Question(QuestionType.QCM_SINGLE, "Which is a goal of SOA?",
                new BigDecimal("2.00"), 0);
        qcm.addChoice(new Choice("Loose coupling", true, 0));
        qcm.addChoice(new Choice("Tight coupling", false, 1));
        exam.addQuestion(qcm);

        Question shortQuestion = new Question(QuestionType.SHORT, "Expand SOA.",
                new BigDecimal("3.00"), 1);
        shortQuestion.addAcceptedAnswer("service oriented architecture");
        exam.addQuestion(shortQuestion);

        return exam;
    }

    @Test
    @DisplayName("the serialised exam carries no answer key of any kind")
    void noAnswerKeys() throws Exception {
        String json = mapper.writeValueAsString(
                ExamResponse.from(examWithKeys(), OPENS.minusSeconds(60)));

        assertThat(json)
                .doesNotContain("correct")
                .doesNotContain("acceptedAnswers")
                .doesNotContain("service oriented architecture");
        // The labels themselves must still be there - a student has to see the options.
        assertThat(json).contains("Loose coupling", "Tight coupling");
    }

    @Test
    @DisplayName("the field names match the frozen contract")
    void contractFieldNames() throws Exception {
        String json = mapper.writeValueAsString(
                ExamResponse.from(examWithKeys(), OPENS.minusSeconds(60)));

        assertThat(json).contains("\"id\"", "\"title\"", "\"courseCode\"", "\"opensAt\"",
                "\"closesAt\"", "\"durationMinutes\"", "\"status\"", "\"questions\"",
                "\"type\"", "\"text\"", "\"points\"", "\"choices\"", "\"label\"");
    }

    @Test
    @DisplayName("instants are ISO-8601 UTC, as section 6.2 requires")
    void isoInstants() throws Exception {
        String json = mapper.writeValueAsString(
                ExamResponse.from(examWithKeys(), OPENS.minusSeconds(60)));

        assertThat(json).contains("2026-12-07T09:00:00Z");
    }

    @Test
    @DisplayName("status is computed from the instant passed in, not stored")
    void computedStatus() {
        Exam exam = examWithKeys();

        assertThat(ExamResponse.from(exam, OPENS.minusSeconds(1)).status())
                .isEqualTo(ExamStatus.PLANNED);
        assertThat(ExamResponse.from(exam, OPENS).status()).isEqualTo(ExamStatus.OPEN);
        assertThat(ExamResponse.from(exam, CLOSES).status()).isEqualTo(ExamStatus.CLOSED);
    }

    @Test
    @DisplayName("questions are a list, never null, and keep their order")
    void questionsAlwaysAList() {
        assertThat(ExamResponse.from(new Exam("t", "SOA101", OPENS, CLOSES, 90), OPENS).questions())
                .isEmpty();

        assertThat(ExamResponse.from(examWithKeys(), OPENS).questions())
                .extracting(QuestionResponse::type)
                .containsExactly(QuestionType.QCM_SINGLE, QuestionType.SHORT);
    }

    @Test
    @DisplayName("points render as a double, matching the contract's format")
    void pointsAsDouble() {
        assertThat(ExamResponse.from(examWithKeys(), OPENS).questions().get(0).points())
                .isEqualTo(2.0d);
    }
}
