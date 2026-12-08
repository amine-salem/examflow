package tn.examflow.simulator;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Talks to exam-service through the gateway: start exam and save answers.
 *
 * <p>Student id travels in {@code X-Student-Id} (decision 1), same as every
 * non-SSE student endpoint.
 */
@Component
public class GatewayClient {

    private final RestClient restClient;

    public GatewayClient(@Value("${examflow.gateway-base-url}") String gatewayBaseUrl,
                         RestClient.Builder restClientBuilder) {
        this.restClient = restClientBuilder.baseUrl(gatewayBaseUrl).build();
    }

    /**
     * {@code POST /exams/{examId}/start} → session id.
     */
    public String startExam(String examId, String studentId) {
        StartExamBody body = restClient.post()
                .uri("/exams/{id}/start", examId)
                .header("X-Student-Id", studentId)
                .retrieve()
                .body(StartExamBody.class);
        if (body == null || body.sessionId() == null) {
            throw new IllegalStateException("start exam returned no sessionId for " + studentId);
        }
        return body.sessionId().toString();
    }

    /**
     * Loads the exam and saves a short answer (or empty QCM) for up to three questions.
     */
    public void saveSampleAnswers(String examId, String sessionId, String studentId) {
        ExamBody exam = restClient.get()
                .uri("/exams/{id}", examId)
                .retrieve()
                .body(ExamBody.class);
        if (exam == null || exam.questions() == null || exam.questions().isEmpty()) {
            return;
        }

        int saved = 0;
        for (QuestionBody question : exam.questions()) {
            if (saved >= 3) {
                break;
            }
            Object payload = answerPayload(question);
            restClient.put()
                    .uri("/sessions/{sid}/answers/{qid}", sessionId, question.id())
                    .header("X-Student-Id", studentId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .toBodilessEntity();
            saved++;
        }
    }

    private static Object answerPayload(QuestionBody question) {
        if ("SHORT".equals(question.type())) {
            return Map.of("text", "simulated answer");
        }
        // QCM_SINGLE / QCM_MULTI: pick the first choice when present, else "no answer".
        if (question.choices() != null && !question.choices().isEmpty()) {
            return Map.of("choiceIds", List.of(question.choices().get(0).id()));
        }
        return Map.of("choiceIds", List.of());
    }

    private record StartExamBody(UUID sessionId) { }

    private record ExamBody(List<QuestionBody> questions) { }

    private record QuestionBody(UUID id, String type, List<ChoiceBody> choices) { }

    private record ChoiceBody(UUID id) { }
}
