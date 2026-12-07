package tn.examflow.exam.submission;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

/**
 * Body of {@code PUT /sessions/{sid}/answers/{qid}}.
 *
 * <p>Send {@code choiceIds} for a QCM question or {@code text} for a SHORT one, never both and
 * never neither - see {@link AnswerPayloadValid}. An empty {@code choiceIds} array is valid and
 * means "no answer", which is not the same as never having answered.
 */
@AnswerPayloadValid
public record SaveAnswerRequest(

        @Schema(description = "For a QCM question. An empty array means no answer.")
        List<UUID> choiceIds,

        @Size(max = 2000)
        @Schema(description = "For a SHORT question.")
        String text) {
}
