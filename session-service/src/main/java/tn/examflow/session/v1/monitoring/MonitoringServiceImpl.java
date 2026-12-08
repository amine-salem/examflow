package tn.examflow.session.v1.monitoring;

import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.ServerCallStreamObserver;
import io.grpc.stub.StreamObserver;
import net.devh.boot.grpc.server.service.GrpcService;
import tn.examflow.session.v1.ActivityEvent;
import tn.examflow.session.v1.ActivitySummary;
import tn.examflow.session.v1.LiveExamRequest;
import tn.examflow.session.v1.MonitoringServiceGrpc;
import tn.examflow.session.v1.SessionEvent;

import java.util.function.Consumer;

@GrpcService
public class MonitoringServiceImpl extends MonitoringServiceGrpc.MonitoringServiceImplBase {

    private final ActivityProcessor processor;
    private final EventBroadcasterImpl broadcaster;

    public MonitoringServiceImpl(ActivityProcessor processor, EventBroadcasterImpl broadcaster) {
        this.processor = processor;
        this.broadcaster = broadcaster;
    }

    // Client streaming: many events in, one summary out
    @Override
    public StreamObserver<ActivityEvent> sendActivityEvents(StreamObserver<ActivitySummary> out) {
        return new StreamObserver<>() {
            private int received, warnings, alerts;
            private boolean failed;

            @Override
            public void onNext(ActivityEvent event) {
                if (failed) return;
                try {
                    ActivityProcessor.Result r = processor.process(event);
                    received++;
                    warnings += r.warnings();
                    alerts += r.alerts();
                } catch (StatusRuntimeException e) {
                    failed = true;
                    out.onError(e);
                }
            }

            @Override
            public void onError(Throwable t) { }

            @Override
            public void onCompleted() {
                if (failed) return;
                out.onNext(ActivitySummary.newBuilder()
                        .setEventsReceived(received)
                        .setWarningsRaised(warnings)
                        .setAlertsRaised(alerts).build());
                out.onCompleted();
            }
        };
    }

    // Bidirectional streaming: Join first, then events in, session events out
    @Override
    public StreamObserver<LiveExamRequest> liveExam(StreamObserver<SessionEvent> out) {
        ServerCallStreamObserver<SessionEvent> call = (ServerCallStreamObserver<SessionEvent>) out;
        LiveExamHandler handler = new LiveExamHandler(call);
        call.setOnCancelHandler(handler::cleanup);   // must be set before returning
        return handler;
    }

    private class LiveExamHandler implements StreamObserver<LiveExamRequest> {
        private final ServerCallStreamObserver<SessionEvent> call;
        private String sessionId;

        // The broadcaster now keys a *set* of listeners per id, so unregister needs the
        // very same Consumer instance back. An inline lambda could not be handed over,
        // and every reconnect would leave a dead consumer in the set forever.
        private Consumer<SessionEvent> listener;

        LiveExamHandler(ServerCallStreamObserver<SessionEvent> call) {
            this.call = call;
        }

        @Override
        public void onNext(LiveExamRequest request) {
            try {
                if (sessionId == null) {
                    if (!request.hasJoin()) {
                        throw Status.INVALID_ARGUMENT
                                .withDescription("first message must be Join").asRuntimeException();
                    }
                    processor.validate(request.getJoin().getSessionId(), request.getJoin().getStudentId());
                    sessionId = request.getJoin().getSessionId();
                    // gRPC streams are not thread-safe: synchronise every onNext
                    listener = ev -> {
                        synchronized (call) { call.onNext(ev); }
                    };
                    broadcaster.register(sessionId, listener);
                } else if (request.hasEvent()) {
                    processor.process(request.getEvent());
                }
            } catch (StatusRuntimeException e) {
                cleanup();
                call.onError(e);
            }
        }

        @Override
        public void onError(Throwable t) { cleanup(); }

        @Override
        public void onCompleted() {
            cleanup();
            call.onCompleted();
        }

        void cleanup() {
            if (sessionId != null) {
                broadcaster.unregister(sessionId, listener);
                sessionId = null;
                listener = null;
            }
        }
    }
}
