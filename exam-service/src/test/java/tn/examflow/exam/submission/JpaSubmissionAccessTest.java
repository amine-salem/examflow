package tn.examflow.exam.submission;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import tn.examflow.exam.port.ErrorCode;
import tn.examflow.exam.port.ExamFlowException;
import tn.examflow.exam.port.NotSessionOwner;
import tn.examflow.exam.port.SessionNotFound;

/**
 * The seam Abedorahmen and Raid call, and the thing that closes the open 403 hole.
 *
 * <p>The repository is mocked: a {@code JpaRepository} has around twenty inherited methods, so a
 * hand-written double is not practical and there is no database here. It is still a plain unit
 * test - no Spring context starts.
 */
class JpaSubmissionAccessTest {

    private static final UUID SID = UUID.fromString("9b1c77aa-0f2d-4a66-8f31-20b5c6d8e912");
    private static final Instant ENDS_AT = Instant.parse("2026-12-07T10:30:00Z");

    private final SubmissionRepository submissions = mock(SubmissionRepository.class);
    private final JpaSubmissionAccess access = new JpaSubmissionAccess(submissions);

    @Nested
    @DisplayName("requireOwner")
    class RequireOwner {

        @Test
        @DisplayName("passes for the owner")
        void owner() {
            when(submissions.findStudentIdById(SID)).thenReturn(Optional.of("S001"));

            assertThatCode(() -> access.requireOwner(SID.toString(), "S001"))
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("another student gets 403 NOT_SESSION_OWNER")
        void otherStudent() {
            when(submissions.findStudentIdById(SID)).thenReturn(Optional.of("S001"));

            assertThatThrownBy(() -> access.requireOwner(SID.toString(), "S002"))
                    .isInstanceOf(NotSessionOwner.class)
                    .extracting(e -> ((ExamFlowException) e).code())
                    .isEqualTo(ErrorCode.NOT_SESSION_OWNER);
        }

        @Test
        @DisplayName("an unknown session gets 404 SESSION_NOT_FOUND")
        void unknown() {
            when(submissions.findStudentIdById(any())).thenReturn(Optional.empty());

            assertThatThrownBy(() -> access.requireOwner(SID.toString(), "S001"))
                    .isInstanceOf(SessionNotFound.class)
                    .extracting(e -> ((ExamFlowException) e).httpStatus())
                    .isEqualTo(404);
        }

        @Test
        @DisplayName("a sid that is not a UUID is a 404, not a 500")
        void notAUuid() {
            // The port takes a String because the gRPC side speaks strings, so junk really does
            // arrive. UUID.fromString would throw IllegalArgumentException, which the advice can
            // only turn into a 500.
            assertThatThrownBy(() -> access.requireOwner("not-a-uuid", "S001"))
                    .isInstanceOf(SessionNotFound.class);
        }

        @Test
        @DisplayName("a null sid is a 404, not a 500")
        void nullSid() {
            assertThatThrownBy(() -> access.requireOwner(null, "S001"))
                    .isInstanceOf(SessionNotFound.class);
        }
    }

    @Nested
    @DisplayName("endsAt")
    class EndsAt {

        @Test
        @DisplayName("returns the stored instant unchanged")
        void stored() {
            when(submissions.findEndsAtById(SID)).thenReturn(Optional.of(ENDS_AT));

            assertThat(access.endsAt(SID.toString())).isEqualTo(ENDS_AT);
        }

        @Test
        @DisplayName("an unknown session gets 404")
        void unknown() {
            when(submissions.findEndsAtById(any())).thenReturn(Optional.empty());

            assertThatThrownBy(() -> access.endsAt(SID.toString()))
                    .isInstanceOf(SessionNotFound.class);
        }
    }
}
