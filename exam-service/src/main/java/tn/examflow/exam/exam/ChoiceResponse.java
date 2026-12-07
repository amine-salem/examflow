package tn.examflow.exam.exam;

import java.util.UUID;

/**
 * One option, on the way out.
 *
 * <p><b>There is deliberately no {@code correct} component.</b> This is the strongest guarantee in
 * the service that an answer key cannot leak: not an annotation that someone could remove, but a
 * type that cannot represent the value. {@code @JsonProperty(WRITE_ONLY)} on
 * {@link ChoiceRequest} is the belt; this is the braces.
 */
public record ChoiceResponse(UUID id, String label) {

    static ChoiceResponse from(Choice choice) {
        return new ChoiceResponse(choice.getId(), choice.getLabel());
    }
}
