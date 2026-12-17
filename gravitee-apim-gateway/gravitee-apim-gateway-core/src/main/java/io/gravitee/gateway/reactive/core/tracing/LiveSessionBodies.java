/*
 * Copyright © 2015 The Gravitee team (http://gravitee.io)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.gravitee.gateway.reactive.core.tracing;

import com.google.common.hash.HashCode;
import com.google.common.hash.Hasher;
import com.google.common.hash.Hashing;
import io.gravitee.gateway.api.buffer.Buffer;
import io.gravitee.gateway.reactive.api.context.http.HttpExecutionContext;
import io.netty.buffer.ByteBuf;
import io.reactivex.rxjava3.core.Flowable;
import io.reactivex.rxjava3.core.FlowableTransformer;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import org.jspecify.annotations.Nullable;

/**
 * The bodies of one request captured by a live session, from their first byte until they are handed to the
 * {@link LiveSessionBodySender} or dropped.
 * <p>
 * Without a decision to wait for, a body is sent as soon as it has ended. A request the session may not keep holds its
 * bodies, request side included, until {@link #keep()} or {@link #drop()}; the decision then also applies to the bodies that
 * end later. Once the session has ended, nothing more is sent.
 * <p>
 * Thread safe: the decision can come from another thread than the one of the request.
 */
public final class LiveSessionBodies {

    static final String ATTR_INTERNAL_LIVE_SESSION_BODIES = "live-session.bodies";

    private enum Decision {
        PENDING,
        KEEP,
        DROP,
    }

    private final LiveSessionBodySender sender;
    private final BooleanSupplier sessionEnded;
    private final List<Followed> unsent = new ArrayList<>();
    private final Map<LiveSessionBodyLog.Side, Followed> latest = new EnumMap<>(LiveSessionBodyLog.Side.class);
    private Decision decision;

    LiveSessionBodies(final LiveSessionBodySender sender, final boolean decisionPending, final BooleanSupplier sessionEnded) {
        this.sender = sender;
        this.sessionEnded = sessionEnded;
        this.decision = decisionPending ? Decision.PENDING : Decision.KEEP;
    }

    /**
     * To call when the request has ended, whichever way: gives up the bodies that have not ended. Those waiting for a
     * decision keep waiting, as it can come after the end of the request. Does nothing for a request without captured bodies.
     */
    public static void end(final HttpExecutionContext ctx) {
        LiveSessionBodies bodies = ctx.getInternalAttribute(ATTR_INTERNAL_LIVE_SESSION_BODIES);
        if (bodies != null) {
            bodies.end();
        }
    }

    public synchronized void keep() {
        if (decision == Decision.PENDING) {
            decision = Decision.KEEP;
            settleEnded();
        }
    }

    public synchronized void drop() {
        if (decision == Decision.PENDING) {
            dropUnsent();
        }
    }

    private void dropUnsent() {
        decision = Decision.DROP;
        unsent.forEach(followed -> followed.body.drop());
        unsent.clear();
    }

    private void dropUnsentIfSessionEnded() {
        if (decision != Decision.DROP && sessionEnded.getAsBoolean()) {
            dropUnsent();
        }
    }

    synchronized void end() {
        for (Followed followed : unsent) {
            if (!followed.ended) {
                followed.body.giveUp(followed.started ? LiveSessionBody.INTERRUPTED : LiveSessionBody.NOT_READ);
                followed.ended = true;
            }
        }
        settleEnded();
    }

    /**
     * @return the id of the latest body of this side when it is still the same one, {@code null} otherwise
     */
    synchronized @Nullable String idOf(final LiveSessionBodyLog.Side side, final int version) {
        Followed followed = latest.get(side);
        return followed != null && followed.version == version ? followed.log.id() : null;
    }

    /**
     * Same as {@link #idOf(LiveSessionBodyLog.Side, int)} for a body already buffered, which can have been set again with the
     * same content.
     */
    synchronized @Nullable String idOf(final LiveSessionBodyLog.Side side, final int version, final Buffer content) {
        Followed followed = latest.get(side);
        if (followed == null || followed.hash == null || followed.body.size() != content.length()) {
            return null;
        }
        Hasher hasher = Followed.newHasher();
        hash(hasher, content);
        if (!followed.hash.equals(hasher.hash())) {
            return null;
        }
        followed.version = version;
        return followed.log.id();
    }

    synchronized void forget(final LiveSessionBodyLog.Side side) {
        latest.remove(side);
    }

    /**
     * Follows a body while it flows to its reader, which gets it untouched whatever happens here.
     */
    FlowableTransformer<Buffer, Buffer> follow(final LiveSessionBodyLog log, final int version) {
        Followed followed = add(log, version);
        return upstream ->
            Flowable.defer(() ->
                start(followed)
                    ? upstream
                        .doOnNext(chunk -> append(followed, chunk))
                        .doOnComplete(() -> finish(followed, null))
                        .doOnError(error -> finish(followed, LiveSessionBody.INTERRUPTED))
                        .doOnCancel(() -> finish(followed, LiveSessionBody.INTERRUPTED))
                    : upstream
            );
    }

    /**
     * Takes a body already buffered.
     */
    void take(final LiveSessionBodyLog log, final int version, final Buffer content) {
        Followed followed = add(log, version);
        start(followed);
        append(followed, content);
        finish(followed, null);
    }

    private synchronized Followed add(final LiveSessionBodyLog log, final int version) {
        Followed followed = new Followed(log, sender.newBody(), version);
        latest.put(log.side(), followed);
        dropUnsentIfSessionEnded();
        if (decision != Decision.DROP) {
            unsent.add(followed);
        } else {
            followed.body.drop();
        }
        return followed;
    }

    /**
     * @return {@code false} when the body was already read once: only its first reading is followed
     */
    private synchronized boolean start(final Followed followed) {
        boolean first = !followed.started && !followed.ended;
        followed.started = true;
        return first;
    }

    private synchronized void append(final Followed followed, final Buffer chunk) {
        if (followed.ended) {
            return;
        }
        dropUnsentIfSessionEnded();
        try {
            followed.body.add(chunk);
            if (followed.body.notCapturedReason() == null) {
                hash(followed.hasher, chunk);
            }
        } catch (RuntimeException e) {
            // A buffer that cannot be read is the business of the reader of the body, never of its observer
            followed.body.giveUp(LiveSessionBody.INTERRUPTED);
        }
    }

    private synchronized void finish(final Followed followed, final @Nullable String notCapturedReason) {
        if (followed.ended) {
            return;
        }
        followed.ended = true;
        if (notCapturedReason != null) {
            followed.body.giveUp(notCapturedReason);
        }
        if (followed.body.notCapturedReason() == null) {
            followed.hash = followed.hasher.hash();
        }
        settleEnded();
    }

    private void settleEnded() {
        dropUnsentIfSessionEnded();
        if (decision == Decision.KEEP) {
            unsent.removeIf(followed -> {
                if (followed.ended) {
                    sender.send(followed.log, followed.body);
                }
                return followed.ended;
            });
        }
    }

    private static void hash(final Hasher hasher, final Buffer content) {
        ByteBuf bytes = content.getNativeBuffer();
        hasher.putBytes(bytes.nioBuffer());
    }

    private static final class Followed {

        private final LiveSessionBodyLog log;
        private final LiveSessionBody body;
        private final Hasher hasher = newHasher();
        private int version;
        private boolean started;
        private boolean ended;
        /** Only known once the body has ended, and never for one given up: the next version is then a new body. */
        private @Nullable HashCode hash;

        private Followed(final LiveSessionBodyLog log, final LiveSessionBody body, final int version) {
            this.log = log;
            this.body = body;
            this.version = version;
        }

        /**
         * Computed chunk by chunk, so that no second copy of the body is needed. It is not cryptographic: a crafted
         * collision would only show a changed body as unchanged in the session.
         */
        private static Hasher newHasher() {
            return Hashing.murmur3_128().newHasher();
        }
    }
}
