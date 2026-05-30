package com.container.audit.grpc;

import com.container.audit.proto.*;
import com.container.audit.service.AuditService;
import com.container.audit.service.BlockService;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.server.service.GrpcService;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.UUID;

@Slf4j
@GrpcService
@RequiredArgsConstructor
public class ConnectionAuditServiceImpl extends ConnectionAuditServiceGrpc.ConnectionAuditServiceImplBase {

    private final AuditService auditService;
    private final BlockService blockService;
    private final ProbeConnectionManager probeConnectionManager;

    private String getDefaultProbeId() {
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (UnknownHostException e) {
            return UUID.randomUUID().toString();
        }
    }

    @Override
    public void reportConnection(ConnectionRequest request, StreamObserver<ConnectionResponse> responseObserver) {
        String probeId = request.getProbeId().isEmpty() ? getDefaultProbeId() : request.getProbeId();
        probeConnectionManager.registerContainer(probeId, request.getContainerId(), request.getContainerName());

        ConnectionResponse response = auditService.auditConnection(request);
        responseObserver.onNext(response);
        responseObserver.onCompleted();
    }

    @Override
    public StreamObserver<ConnectionRequest> streamConnections(StreamObserver<ConnectionResponse> responseObserver) {
        final String[] probeIdHolder = new String[1];

        return new StreamObserver<ConnectionRequest>() {
            @Override
            public void onNext(ConnectionRequest request) {
                String pid = request.getProbeId().isEmpty() ? getDefaultProbeId() : request.getProbeId();
                if (probeIdHolder[0] == null) {
                    probeIdHolder[0] = pid;
                    probeConnectionManager.registerProbe(pid, responseObserver);
                }
                probeConnectionManager.registerContainer(pid, request.getContainerId(), request.getContainerName());

                ConnectionResponse response = auditService.auditConnection(request);
                responseObserver.onNext(response);
            }

            @Override
            public void onError(Throwable t) {
                log.error("gRPC stream error: {}", t.getMessage());
                if (probeIdHolder[0] != null) {
                    probeConnectionManager.unregisterProbe(probeIdHolder[0]);
                }
            }

            @Override
            public void onCompleted() {
                log.info("gRPC stream completed");
                if (probeIdHolder[0] != null) {
                    probeConnectionManager.unregisterProbe(probeIdHolder[0]);
                }
                responseObserver.onCompleted();
            }
        };
    }

    @Override
    public void batchReport(BatchConnectionRequest request, StreamObserver<BatchConnectionResponse> responseObserver) {
        int count = request.getConnectionsCount();

        if (count == 0) {
            responseObserver.onNext(BatchConnectionResponse.newBuilder()
                    .setAllowed(true)
                    .setMessage("Empty batch")
                    .setReceivedAt(System.currentTimeMillis())
                    .setOverload(auditService.isOverload())
                    .setSuggestedRate(auditService.getSuggestedRate())
                    .build());
            responseObserver.onCompleted();
            return;
        }

        String probeId = request.getConnectionsList().get(0).getProbeId();
        if (probeId.isEmpty()) probeId = getDefaultProbeId();

        if (!request.getConnectionsList().isEmpty()) {
            ConnectionRequest first = request.getConnectionsList().get(0);
            probeConnectionManager.registerContainer(probeId, first.getContainerId(), first.getContainerName());
        }

        auditService.auditBatch(request.getConnectionsList());

        BatchConnectionResponse response = BatchConnectionResponse.newBuilder()
                .setAllowed(true)
                .setMessage("Batch processed: " + count + " connections")
                .setReceivedAt(System.currentTimeMillis())
                .setOverload(auditService.isOverload())
                .setSuggestedRate(auditService.getSuggestedRate())
                .build();

        responseObserver.onNext(response);
        responseObserver.onCompleted();
    }
}
