package tn.examflow.exam.integration.session;

import com.google.protobuf.Timestamp;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import tn.examflow.exam.port.DependencyUnavailable;
import tn.examflow.exam.port.ErrorCode;
import tn.examflow.exam.port.NotSessionOwner;
import tn.examflow.exam.port.SessionClosed;
import tn.examflow.exam.port.SessionConflict;
import tn.examflow.exam.port.SessionEvent;
import tn.examflow.exam.port.SessionNotFound;
import tn.examflow.exam.port.SessionPort;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Covers the defects found reviewing PR #14. Every test here fails against the version that
 * was merged, which is the point: the build was green while all of this was broken.
 *
 * <p>No Spring context and no gRPC server - the mapping is pure and tested as such.
 */
class SessionGrpcAdapterTest {

    private final SessionGrpcAdapter adapter = new SessionGrpcAdapter();

    private static Timestamp ts(long seconds, int nanos) {
        return Timestamp.newBuilder().setSeconds(seconds).setNanos(nanos).build();
    }

    private static tn.examflow.session.v1.SessionEvent.Builder event() {
        return tn.examflow.session.v1.SessionEvent.newBuilder()
                .setSessionId("sid-1")
                .setServerTime(ts(1765000000L, 123_456_789));
    }

    @Nested
    @DisplayName("gRPC status to domain exception (contracts/errors.md)")
    class StatusMapping {

        private RuntimeException translate(Status status) {
            return adapter.translate(
                    new StatusRuntimeException(status.withDescription("boom")), "sid-1", "S001");
        }

        @Test
        @DisplayName("PERMISSION_DENIED becomes NotSessionOwner, 403 - was an unmapped 500")
        void permissionDenied() {
            RuntimeException mapped = translate(Status.PERMISSION_DENIED);

            assertThat(mapped).isInstanceOf(NotSessionOwner.class);
            NotSessionOwner owner = (NotSessionOwner) mapped;
            assertThat(owner.code()).isEqualTo(ErrorCode.NOT_SESSION_OWNER);
            assertThat(owner.httpStatus()).isEqualTo(403);
        }

        @Test
        @DisplayName("NOT_FOUND carries the real session id, not the string \"unknown\"")
        void notFoundNamesTheSession() {
            RuntimeException mapped = translate(Status.NOT_FOUND);

            assertThat(mapped).isInstanceOf(SessionNotFound.class);
            assertThat(mapped.getMessage()).contains("sid-1").doesNotContain("unknown");
        }

        @Test
        @DisplayName("FAILED_PRECONDITION becomes SessionClosed, 409")
        void failedPrecondition() {
            RuntimeException mapped = translate(Status.FAILED_PRECONDITION);

            assertThat(mapped).isInstanceOf(SessionClosed.class);
            assertThat(((SessionClosed) mapped).httpStatus()).isEqualTo(409);
        }

        @Test
        @DisplayName("ALREADY_EXISTS becomes SessionConflict, 409")
        void alreadyExists() {
            assertThat(translate(Status.ALREADY_EXISTS))
                    .isInstanceOf(SessionConflict.class)
                    .extracting(e -> ((SessionConflict) e).httpStatus())
                    .isEqualTo(409);
        }

        @Test
        @DisplayName("UNAVAILABLE and DEADLINE_EXCEEDED become 503 with Retry-After")
        void unavailable() {
            for (Status status : List.of(Status.UNAVAILABLE, Status.DEADLINE_EXCEEDED)) {
                RuntimeException mapped = translate(status);

                assertThat(mapped).isInstanceOf(DependencyUnavailable.class);
                DependencyUnavailable down = (DependencyUnavailable) mapped;
                assertThat(down.code()).isEqualTo(ErrorCode.SESSION_SERVICE_UNAVAILABLE);
                assertThat(down.httpStatus()).isEqualTo(503);
                assertThat(down.retryAfterSeconds()).isEqualTo(5);
            }
        }

        @Test
        @DisplayName("an unmapped status is still a 503, never a raw StatusRuntimeException")
        void unknownStatusNeverLeaks() {
            RuntimeException mapped = translate(Status.RESOURCE_EXHAUSTED);

            assertThat(mapped)
                    .isInstanceOf(DependencyUnavailable.class)
                    .isNotInstanceOf(StatusRuntimeException.class);
        }
    }

    @Nested
    @DisplayName("protobuf event to sealed SessionEvent")
    class EventMapping {

        @Test
        @DisplayName("Alert maps to SessionEvent.Alert - used to return null")
        void alertIsNoLongerDropped() {
            SessionEvent mapped = adapter.toPortEvent(event()
                    .setAlert(tn.examflow.session.v1.Alert.newBuilder()
                            .setExamId("exam-1")
                            .setSessionId("sid-1")
                            .setStudentId("S001")
                            .setKind("PASTE")
                            .setLevel("ALERT")
                            .build())
                    .build());

            assertThat(mapped).isInstanceOf(SessionEvent.Alert.class);
            SessionEvent.Alert alert = (SessionEvent.Alert) mapped;
            assertThat(alert.examId()).isEqualTo("exam-1");
            assertThat(alert.studentId()).isEqualTo("S001");
            assertThat(alert.kind()).isEqualTo(SessionEvent.Kind.PASTE);
            assertThat(alert.level()).isEqualTo(SessionEvent.Level.ALERT);
        }

        @Test
        @DisplayName("PresenceChanged maps to SessionEvent.PresenceChanged - used to return null")
        void presenceIsNoLongerDropped() {
            SessionEvent mapped = adapter.toPortEvent(event()
                    .setPresenceChanged(tn.examflow.session.v1.PresenceChanged.newBuilder()
                            .setExamId("exam-1")
                            .setSessionId("sid-1")
                            .setStudentId("S001")
                            .setState("DISCONNECTED")
                            .build())
                    .build());

            assertThat(mapped).isInstanceOf(SessionEvent.PresenceChanged.class);
            assertThat(((SessionEvent.PresenceChanged) mapped).state())
                    .isEqualTo(SessionEvent.PresenceState.DISCONNECTED);
        }

        @Test
        @DisplayName("Warning keeps its kind - used to be hardcoded null")
        void warningKeepsKind() {
            SessionEvent mapped = adapter.toPortEvent(event()
                    .setWarning(tn.examflow.session.v1.Warning.newBuilder()
                            .setKind("TAB_SWITCH")
                            .setCount(2)
                            .setMessage("stay on the page")
                            .build())
                    .build());

            SessionEvent.Warning warning = (SessionEvent.Warning) mapped;
            assertThat(warning.kind()).isEqualTo(SessionEvent.Kind.TAB_SWITCH);
            assertThat(warning.count()).isEqualTo(2);
            assertThat(warning.message()).isEqualTo("stay on the page");
        }

        @Test
        @DisplayName("Closed keeps its reason and closedAt - both used to be null")
        void closedKeepsReason() {
            SessionEvent mapped = adapter.toPortEvent(event()
                    .setSessionClosed(tn.examflow.session.v1.SessionClosed.newBuilder()
                            .setReason("SUBMITTED")
                            .setClosedAt(ts(1765000500L, 0))
                            .build())
                    .build());

            SessionEvent.Closed closed = (SessionEvent.Closed) mapped;
            assertThat(closed.reason()).isEqualTo(SessionEvent.CloseReason.SUBMITTED);
            assertThat(closed.closedAt()).isEqualTo(Instant.ofEpochSecond(1765000500L));
        }

        @Test
        @DisplayName("an unrecognised enum value degrades to null instead of killing the stream")
        void unknownEnumValueIsTolerated() {
            SessionEvent mapped = adapter.toPortEvent(event()
                    .setWarning(tn.examflow.session.v1.Warning.newBuilder()
                            .setKind("SOMETHING_NEW")
                            .setCount(1)
                            .build())
                    .build());

            assertThat(((SessionEvent.Warning) mapped).kind()).isNull();
        }

        @Test
        @DisplayName("an empty payload yields null rather than a half-built event")
        void emptyPayload() {
            assertThat(adapter.toPortEvent(event().build())).isNull();
        }
    }

    @Nested
    @DisplayName("timestamps")
    class Timestamps {

        @Test
        @DisplayName("nanoseconds survive - the previous version truncated to whole seconds")
        void nanosArePreserved() {
            Instant mapped = SessionGrpcAdapter.toInstant(ts(1765000000L, 123_456_789));

            assertThat(mapped).isEqualTo(Instant.ofEpochSecond(1765000000L, 123_456_789));
            assertThat(mapped.getNano()).isEqualTo(123_456_789);
        }

        @Test
        @DisplayName("a round trip through protobuf loses nothing")
        void roundTrip() {
            Instant original = Instant.parse("2026-12-07T09:00:00.123456789Z");

            assertThat(SessionGrpcAdapter.toInstant(SessionGrpcAdapter.toTimestamp(original)))
                    .isEqualTo(original);
        }

        @Test
        @DisplayName("an unset Timestamp is null, not 1970-01-01")
        void unsetIsNull() {
            assertThat(SessionGrpcAdapter.toInstant(Timestamp.getDefaultInstance())).isNull();
        }
    }

    @Nested
    @DisplayName("SessionInfo")
    class Info {

        @Test
        @DisplayName("closeReason is carried through - used to be hardcoded null")
        void closeReasonIsCarried() {
            SessionPort.SessionInfo mapped = adapter.toPortInfo(
                    tn.examflow.session.v1.SessionInfo.newBuilder()
                            .setSessionId("sid-1")
                            .setExamId("exam-1")
                            .setStudentId("S001")
                            .setStatus("CLOSED")
                            .setStartedAt(ts(1765000000L, 0))
                            .setEndsAt(ts(1765003600L, 0))
                            .setServerTime(ts(1765000500L, 500_000_000))
                            .setRemainingMs(3100000)
                            .setCloseReason("EXPIRED")
                            .build());

            assertThat(mapped.status()).isEqualTo(SessionPort.Status.CLOSED);
            assertThat(mapped.closeReason()).isEqualTo(SessionEvent.CloseReason.EXPIRED);
            assertThat(mapped.serverTime().getNano()).isEqualTo(500_000_000);
        }

        @Test
        @DisplayName("an open session has no close reason")
        void openHasNoCloseReason() {
            SessionPort.SessionInfo mapped = adapter.toPortInfo(
                    tn.examflow.session.v1.SessionInfo.newBuilder()
                            .setSessionId("sid-1")
                            .setStatus("OPEN")
                            .build());

            assertThat(mapped.status()).isEqualTo(SessionPort.Status.OPEN);
            assertThat(mapped.closeReason()).isNull();
        }
    }

    /**
     * {@code sendActivity} used to throw {@code UnsupportedOperationException} on purpose,
     * because {@code SendActivityEvents} lives on {@code MonitoringService} and this adapter
     * only held a {@code SessionService} stub. It is implemented now, so what is worth testing
     * is the mapping onto the proto message - the part that is pure and has no server in it.
     * The call itself is proven end to end against the real stack.
     */
    @Nested
    @DisplayName("sendActivity mapping")
    class Activity {

        @Test
        @DisplayName("every port activity type maps to its proto counterpart")
        void everyTypeMaps() {
            // Driven off values() so adding a type to the port enum fails here rather than
            // silently sending ACTIVITY_TYPE_UNSPECIFIED for it.
            for (SessionPort.ActivityType type : SessionPort.ActivityType.values()) {
                tn.examflow.session.v1.ActivityType mapped =
                        SessionGrpcAdapter.toProtoActivityType(type);

                assertThat(mapped)
                        .as("%s must not fall through to UNSPECIFIED", type)
                        .isNotEqualTo(tn.examflow.session.v1.ActivityType.ACTIVITY_TYPE_UNSPECIFIED);
                assertThat(mapped.name()).isEqualTo("ACTIVITY_TYPE_" + type.name());
            }
        }

        @Test
        @DisplayName("the proto event carries the session, the student and a nanosecond instant")
        void eventCarriesIdentityAndTime() {
            Instant at = Instant.parse("2026-12-08T10:00:00.123456789Z");

            tn.examflow.session.v1.ActivityEvent proto = SessionGrpcAdapter.toProtoActivity(
                    "sid-1", "S001",
                    new SessionPort.ActivityEvent(SessionPort.ActivityType.PASTE, at));

            assertThat(proto.getSessionId()).isEqualTo("sid-1");
            assertThat(proto.getStudentId())
                    .as("session-service attributes the alert to this student")
                    .isEqualTo("S001");
            assertThat(proto.getType())
                    .isEqualTo(tn.examflow.session.v1.ActivityType.ACTIVITY_TYPE_PASTE);
            assertThat(SessionGrpcAdapter.toInstant(proto.getOccurredAt()))
                    .as("truncating to whole seconds would reorder events inside one batch")
                    .isEqualTo(at);
        }
    }
}
