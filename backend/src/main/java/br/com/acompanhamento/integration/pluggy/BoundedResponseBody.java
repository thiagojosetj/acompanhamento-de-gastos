package br.com.acompanhamento.integration.pluggy;

import java.io.IOException;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;

final class BoundedResponseBody implements HttpResponse.BodySubscriber<byte[]> {
    private static final int MAX_BYTES = 1_048_576;

    private final CompletableFuture<byte[]> result = new CompletableFuture<>();
    private byte[] bytes = new byte[0];
    private int size;
    private Flow.Subscription subscription;

    static BoundedResponseBody forResponse(HttpResponse.ResponseInfo ignored) {
        return new BoundedResponseBody();
    }

    @Override
    public CompletionStage<byte[]> getBody() {
        return result;
    }

    @Override
    public void onSubscribe(Flow.Subscription value) {
        if (subscription != null || result.isDone()) {
            value.cancel();
            return;
        }
        subscription = value;
        value.request(1);
    }

    @Override
    public void onNext(List<ByteBuffer> buffers) {
        if (result.isDone()) return;
        for (ByteBuffer part : buffers) {
            int count = part.remaining();
            if (count > MAX_BYTES - size) {
                result.completeExceptionally(new IOException("Provider response too large"));
                subscription.cancel();
                return;
            }
            int required = size + count;
            if (required > bytes.length) {
                bytes = Arrays.copyOf(bytes, Math.clamp(2L * bytes.length, required, MAX_BYTES));
            }
            part.get(bytes, size, count);
            size = required;
        }
        subscription.request(1);
    }

    @Override
    public void onError(Throwable error) {
        result.completeExceptionally(error);
    }

    @Override
    public void onComplete() {
        result.complete(size == bytes.length ? bytes : Arrays.copyOf(bytes, size));
    }
}
