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

import io.github.sendablemetatype.netty.util.nethernet.TransportIdentityBinding;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * Allows an unbound LAN join only when its client data is signed, echoes the endpoint nonce, and
 * has not already been used. The nonce is public and endpoint-scoped by the Bedrock LAN protocol;
 * the replay cache blocks exact token reuse but cannot prevent a live relay.
 */
public final class LanLoginPolicy {
    public static final LanLoginPolicy INSTANCE = new LanLoginPolicy(System::nanoTime);

    private static final long REPLAY_TTL_NANOS = 2 * 60 * 1_000_000_000L;
    private static final int MAX_REPLAY_ENTRIES = 8192;

    private final LongSupplier clock;
    private final LinkedHashMap<String, Long> usedClientData = new LinkedHashMap<>();

    LanLoginPolicy(LongSupplier clock) {
        this.clock = clock;
    }

    public synchronized boolean trusted(boolean signedChain, boolean validEducationClient, boolean lanSource,
                                        TransportIdentityBinding.State bindingState, boolean nonceMatches,
                                        String clientJwt) {
        if (!(signedChain || validEducationClient) || !lanSource
                || bindingState != TransportIdentityBinding.State.NONE || !nonceMatches
                || clientJwt == null || clientJwt.isBlank()) {
            return false;
        }
        return useOnce(clientJwt);
    }

    synchronized void clear() {
        usedClientData.clear();
    }

    private boolean useOnce(String clientJwt) {
        long now = clock.getAsLong();
        Iterator<Map.Entry<String, Long>> iterator = usedClientData.entrySet().iterator();
        while (iterator.hasNext()) {
            if (iterator.next().getValue() <= now) {
                iterator.remove();
            }
        }

        String fingerprint = fingerprint(clientJwt);
        if (usedClientData.containsKey(fingerprint)) {
            return false;
        }
        while (usedClientData.size() >= MAX_REPLAY_ENTRIES) {
            usedClientData.remove(usedClientData.keySet().iterator().next());
        }
        usedClientData.put(fingerprint, now + REPLAY_TTL_NANOS);
        return true;
    }

    private static String fingerprint(String clientJwt) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(clientJwt.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by the Java runtime", e);
        }
    }
}
