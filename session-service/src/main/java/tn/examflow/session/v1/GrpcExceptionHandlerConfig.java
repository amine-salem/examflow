package tn.examflow.session.v1;

import io.grpc.Status;
import net.devh.boot.grpc.server.advice.GrpcAdvice;
import net.devh.boot.grpc.server.advice.GrpcExceptionHandler;

@GrpcAdvice
public class GrpcExceptionHandlerConfig {

    @GrpcExceptionHandler(RuntimeException.class)
    public Status handleRuntimeException(RuntimeException e) {
        if (e.getMessage() != null && e.getMessage().contains("NOT_FOUND")) {
            return Status.NOT_FOUND.withDescription(e.getMessage());
        }
        if (e.getMessage() != null && e.getMessage().contains("FAILED_PRECONDITION")) {
            return Status.FAILED_PRECONDITION.withDescription(e.getMessage());
        }
        return Status.INTERNAL.withDescription(e.getMessage());
    }
}
