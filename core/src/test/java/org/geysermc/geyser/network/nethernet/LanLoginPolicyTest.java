/*
 * Copyright (c) 2026 GeyserMC and RealmsNetwork.
 */

package org.geysermc.geyser.network.nethernet;

import io.github.sendablemetatype.netty.util.nethernet.TransportIdentityBinding;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LanLoginPolicyTest {
    @Test
    void acceptsOnlySignedLanLoginsWithTheEndpointNonceAndNoTransportBinding() {
        LanLoginPolicy policy = new LanLoginPolicy(System::nanoTime);
        assertTrue(policy.trusted(true, false, true, TransportIdentityBinding.State.NONE, true, "signed-client-jwt"));
        assertFalse(policy.trusted(false, false, true, TransportIdentityBinding.State.NONE, true, "unsigned-client-jwt"));
        assertTrue(policy.trusted(false, true, true, TransportIdentityBinding.State.NONE, true, "education-client-jwt"));
        assertFalse(policy.trusted(true, false, false, TransportIdentityBinding.State.NONE, true, "not-lan"));
        assertFalse(policy.trusted(true, false, true, TransportIdentityBinding.State.PENDING, true, "bound"));
        assertFalse(policy.trusted(true, false, true, TransportIdentityBinding.State.NONE, false, "wrong-nonce"));
        assertFalse(policy.trusted(true, false, true, TransportIdentityBinding.State.NONE, true, ""));
    }

    @Test
    void rejectsReplayedClientDataAndExpiresOldFingerprints() {
        AtomicLong clock = new AtomicLong(1);
        LanLoginPolicy policy = new LanLoginPolicy(clock::get);

        assertTrue(policy.trusted(true, false, true, TransportIdentityBinding.State.NONE, true, "same-jwt"));
        assertFalse(policy.trusted(true, false, true, TransportIdentityBinding.State.NONE, true, "same-jwt"));

        clock.addAndGet(2 * 60 * 1_000_000_000L + 1);
        assertTrue(policy.trusted(true, false, true, TransportIdentityBinding.State.NONE, true, "same-jwt"));
    }
}
