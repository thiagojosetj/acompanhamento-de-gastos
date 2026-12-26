package br.com.acompanhamento.integration.pluggy;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Flow;
import org.junit.jupiter.api.Test;

class BoundedResponseBodyTest {
    private static final int LIMIT = 1_048_576;
    private final BoundedResponseBody body = new BoundedResponseBody();
    private final Subscription subscription = new Subscription();

    @Test
    void keepsInterleavedResponsesAndTheirFailuresSeparate() {
        var first = BoundedResponseBody.forResponse(null);
        var second = BoundedResponseBody.forResponse(null);
        var other = new Subscription();
        first.onSubscribe(subscription);
        second.onSubscribe(other);

        first.onNext(List.of(ByteBuffer.wrap(new byte[] {1})));
        second.onNext(List.of(ByteBuffer.wrap(new byte[] {2})));
        first.onNext(List.of(ByteBuffer.allocate(LIMIT)));
        assertTrue(first.getBody().toCompletableFuture().isCompletedExceptionally());
        assertEquals(1, subscription.cancellations);
        assertFalse(second.getBody().toCompletableFuture().isDone());

        second.onNext(List.of(ByteBuffer.wrap(new byte[] {3})));
        second.onComplete();
        assertArrayEquals(new byte[] {2, 3}, second.getBody().toCompletableFuture().getNow(null));
        assertEquals(0, other.cancellations);
    }

    @Test
    void copiesEachSliceBeforeThePublisherReusesItAndOmitsUnusedCapacity() {
        body.onSubscribe(subscription);
        var source = ByteBuffer.allocateDirect(8);
        source.putInt(0x01020304).flip();
        body.onNext(List.of(source.asReadOnlyBuffer()));
        source.clear().putShort((short) 0x0506).flip();
        body.onNext(List.of(source));
        assertFalse(source.hasRemaining());
        source.clear().put((byte) 7).flip();
        body.onNext(List.of(ByteBuffer.allocate(0), source));
        source.put(0, (byte) 8);
        body.onComplete();
        assertArrayEquals(new byte[] {1, 2, 3, 4, 5, 6, 7}, body.getBody().toCompletableFuture().getNow(null));
    }

    @Test
    void requestsOneBatchAtATimeAndReadsOnlyRemainingBytesInOrder() {
        var result = body.getBody().toCompletableFuture();
        body.onSubscribe(subscription);
        assertEquals(List.of(1L), subscription.demand);
        var first = ByteBuffer.wrap(new byte[] {9, 1, 2, 9}, 1, 2).asReadOnlyBuffer();
        var second = ByteBuffer.allocateDirect(1).put((byte) 3).flip();
        body.onNext(List.of(first, second));
        assertEquals(List.of(1L, 1L), subscription.demand);
        assertFalse(result.isDone());
        body.onNext(List.of(ByteBuffer.wrap(new byte[] {4})));
        assertEquals(List.of(1L, 1L, 1L), subscription.demand);
        body.onComplete();
        assertArrayEquals(new byte[] {1, 2, 3, 4}, result.getNow(null));
        assertEquals(0, subscription.cancellations);
    }

    @Test
    void acceptsExactlyOneMebibyteAcrossBatches() {
        body.onSubscribe(subscription);
        byte[] expected = new byte[LIMIT];
        expected[0] = 11;
        expected[LIMIT - 1] = 12;
        body.onNext(List.of(ByteBuffer.wrap(expected, 0, LIMIT - 1)));
        body.onNext(List.of(ByteBuffer.wrap(expected, LIMIT - 1, 1), ByteBuffer.allocate(0)));
        body.onComplete();
        assertArrayEquals(expected, body.getBody().toCompletableFuture().getNow(null));
        assertEquals(0, subscription.cancellations);
    }

    @Test
    void cancelsBeforeReadingTheFirstExcessBufferAndIgnoresLateBatches() {
        var result = body.getBody().toCompletableFuture();
        body.onSubscribe(subscription);
        body.onNext(List.of(ByteBuffer.allocate(LIMIT - 1)));
        var excess = ByteBuffer.allocate(2);
        var tail = ByteBuffer.allocate(1);
        body.onNext(List.of(excess, tail));
        assertEquals(1, subscription.cancellations);
        assertEquals(List.of(1L, 1L), subscription.demand);
        assertEquals(0, excess.position());
        assertEquals(0, tail.position());
        assertTrue(result.isCompletedExceptionally());
        var failure = assertThrows(CompletionException.class, () -> result.getNow(null));
        assertInstanceOf(IOException.class, failure.getCause());

        body.onNext(List.of(tail));
        body.onComplete();
        assertTrue(result.isCompletedExceptionally());
        assertEquals(0, tail.position());
        assertEquals(1, subscription.cancellations);
        assertEquals(List.of(1L, 1L), subscription.demand);
    }

    @Test
    void rejectsAnOversizedFirstBatchWithoutRequestingMore() {
        body.onSubscribe(subscription);
        body.onNext(List.of(ByteBuffer.allocate(LIMIT), ByteBuffer.allocate(1)));
        assertEquals(1, subscription.cancellations);
        assertEquals(List.of(1L), subscription.demand);
        assertTrue(body.getBody().toCompletableFuture().isCompletedExceptionally());
    }

    @Test
    void preservesTheOriginalFailureAndStopsRequestingData() {
        body.onSubscribe(subscription);
        var error = new IOException("synthetic stream failure");
        body.onError(error);
        body.onNext(List.of(ByteBuffer.allocate(1)));
        body.onComplete();
        var result = body.getBody().toCompletableFuture();
        var failure = assertThrows(CompletionException.class, () -> result.getNow(null));
        assertSame(error, failure.getCause());
        assertEquals(List.of(1L), subscription.demand);
    }

    @Test
    void cancelsASecondSubscriptionWithoutReplacingTheFirst() {
        var second = new Subscription();
        body.onSubscribe(subscription);
        body.onSubscribe(second);
        body.onNext(List.of());
        assertEquals(1, second.cancellations);
        assertTrue(second.demand.isEmpty());
        assertEquals(List.of(1L, 1L), subscription.demand);
        assertEquals(0, subscription.cancellations);
    }

    @Test
    void cancelsTheSubscriptionIfTheBodyWasAlreadyCancelled() {
        body.getBody().toCompletableFuture().cancel(false);
        body.onSubscribe(subscription);
        assertEquals(1, subscription.cancellations);
        assertTrue(subscription.demand.isEmpty());
    }

    @Test
    void emptyResponseCompletesWithoutAcceptingLateData() {
        body.onSubscribe(subscription);
        body.onComplete();
        var late = ByteBuffer.wrap(new byte[] {1});
        body.onNext(List.of(late));
        assertArrayEquals(new byte[0], body.getBody().toCompletableFuture().getNow(null));
        assertEquals(0, late.position());
        assertEquals(List.of(1L), subscription.demand);
    }

    private static final class Subscription implements Flow.Subscription {
        private final List<Long> demand = new ArrayList<>();
        private int cancellations;

        @Override public void request(long n) { demand.add(n); }
        @Override public void cancel() { cancellations++; }
    }
}
