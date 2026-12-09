/*
 * Copyright (c) 2026 GeyserMC and RealmsNetwork.
 */

package org.geysermc.geyser.network.nethernet;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UnsignedLanDiscoverySourceTest {
    @Test
    void stripsOnlyTheSdpIdentityAttribute() {
        String answer = "v=0\r\na=identity:server-signature\r\na=ice-ufrag:abcd\r\na=fingerprint:sha-256 AA:BB\r\n";

        String result = UnsignedLanDiscoverySource.withoutIdentity(answer);

        assertFalse(result.contains("a=identity:"));
        assertTrue(result.contains("a=ice-ufrag:abcd"));
        assertTrue(result.contains("a=fingerprint:sha-256 AA:BB"));
    }
}
