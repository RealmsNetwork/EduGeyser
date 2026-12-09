/*
 * Copyright (c) 2026 GeyserMC and RealmsNetwork.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in
 * all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
 * THE SOFTWARE.
 */

package org.geysermc.geyser.network.nethernet;

import io.github.sendablemetatype.netty.channel.nethernet.engine.IceServer;
import io.github.sendablemetatype.netty.channel.nethernet.signaling.Join;
import io.github.sendablemetatype.netty.channel.nethernet.signaling.JoinRefusal;
import io.github.sendablemetatype.netty.channel.nethernet.signaling.JoinSink;
import io.github.sendablemetatype.netty.channel.nethernet.signaling.JoinSource;
import io.github.sendablemetatype.netty.channel.nethernet.signaling.RemoteSignal;
import io.github.sendablemetatype.netty.channel.nethernet.signaling.ReplyPath;
import io.github.sendablemetatype.netty.channel.nethernet.signaling.SharedIcePort;
import io.github.sendablemetatype.netty.channel.nethernet.signaling.SignalingHealth;
import io.github.sendablemetatype.netty.util.nethernet.OfferPolicy;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * LAN discovery compatibility for Bedrock clients that expect the server's SDP answer without an
 * identity attribute. The login is authenticated separately by the signed client data and LAN nonce.
 */
final class UnsignedLanDiscoverySource implements JoinSource {
    private static final Pattern IDENTITY_ATTRIBUTE =
            Pattern.compile("(?m)^a=identity:[^\\r\\n]*\\r?\\n?");

    private final JoinSource delegate;

    UnsignedLanDiscoverySource(JoinSource delegate) {
        this.delegate = delegate;
    }

    static String withoutIdentity(String sdp) {
        return IDENTITY_ATTRIBUTE.matcher(sdp).replaceAll("");
    }

    @Override
    public void start(JoinSink sink) {
        delegate.start(new JoinSink() {
            @Override
            public void join(Join join) {
                sink.join(new Join(join.connectionId(), join.remoteNetworkId(), join.offer(), join.source(),
                        new UnsignedReplyPath(join.reply())));
            }

            @Override
            public boolean admits(io.github.sendablemetatype.netty.channel.nethernet.address.SourcedAddress source) {
                return sink.admits(source);
            }

            @Override
            public Optional<SharedIcePort> sharedIcePort() {
                return sink.sharedIcePort();
            }
        });
    }

    @Override
    public SignalingHealth health() {
        return delegate.health();
    }

    @Override
    public void addHealthListener(Consumer<SignalingHealth> listener) {
        delegate.addHealthListener(listener);
    }

    @Override
    public void removeHealthListener(Consumer<SignalingHealth> listener) {
        delegate.removeHealthListener(listener);
    }

    @Override
    public List<IceServer> iceServers() {
        return delegate.iceServers();
    }

    @Override
    public boolean oneJoinPerNetworkId() {
        return delegate.oneJoinPerNetworkId();
    }

    @Override
    public OfferPolicy defaultOfferPolicy() {
        return delegate.defaultOfferPolicy();
    }

    @Override
    public void close() {
        delegate.close();
    }

    @Override
    public CompletionStage<Void> termination() {
        return delegate.termination();
    }

    private record UnsignedReplyPath(ReplyPath delegate) implements ReplyPath {
        @Override
        public boolean trickles() {
            return delegate.trickles();
        }

        @Override
        public CompletionStage<Void> answer(String sdp) {
            return delegate.answer(withoutIdentity(sdp));
        }

        @Override
        public CompletionStage<Void> candidate(String candidate) {
            return delegate.candidate(candidate);
        }

        @Override
        public CompletionStage<Void> refuse(JoinRefusal refusal) {
            return delegate.refuse(refusal);
        }

        @Override
        public void onRemoteSignal(Consumer<RemoteSignal> handler) {
            delegate.onRemoteSignal(handler);
        }

        @Override
        public CompletionStage<Void> abandoned() {
            return delegate.abandoned();
        }

        @Override
        public void connected() {
            delegate.connected();
        }

        @Override
        public void finished() {
            delegate.finished();
        }
    }
}
