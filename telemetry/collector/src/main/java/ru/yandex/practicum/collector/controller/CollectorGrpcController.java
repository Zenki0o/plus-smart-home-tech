package ru.yandex.practicum.collector.controller;

import com.google.protobuf.Empty;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import net.devh.boot.grpc.server.service.GrpcService;
import ru.yandex.practicum.collector.grpc.GrpcEventPublisher;
import ru.yandex.practicum.grpc.telemetry.collector.CollectorControllerGrpc;
import ru.yandex.practicum.grpc.telemetry.event.HubEventProto;
import ru.yandex.practicum.grpc.telemetry.event.SensorEventProto;

import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

@GrpcService
public class CollectorGrpcController extends CollectorControllerGrpc.CollectorControllerImplBase {

    private final GrpcEventPublisher publisher;

    public CollectorGrpcController(GrpcEventPublisher publisher) {
        this.publisher = publisher;
    }

    @Override
    public void collectSensorEvent(SensorEventProto request, StreamObserver<Empty> observer) {
        publish(() -> publisher.publish(request), observer);
    }

    @Override
    public void collectHubEvent(HubEventProto request, StreamObserver<Empty> observer) {
        publish(() -> publisher.publish(request), observer);
    }

    private void publish(Supplier<CompletableFuture<Void>> operation, StreamObserver<Empty> observer) {
        CompletableFuture<Void> publication;
        try {
            publication = operation.get();
        } catch (IllegalArgumentException failure) {
            observer.onError(Status.INVALID_ARGUMENT.withDescription(failure.getMessage()).asRuntimeException());
            return;
        } catch (RuntimeException failure) {
            observer.onError(Status.INTERNAL.withDescription("Could not process the event")
                    .withCause(failure)
                    .asRuntimeException());
            return;
        }

        publication.whenComplete((ignored, failure) -> {
            if (failure != null) {
                observer.onError(Status.UNAVAILABLE.withDescription("Kafka publication failed")
                        .withCause(failure)
                        .asRuntimeException());
                return;
            }
            observer.onNext(Empty.getDefaultInstance());
            observer.onCompleted();
        });
    }
}
