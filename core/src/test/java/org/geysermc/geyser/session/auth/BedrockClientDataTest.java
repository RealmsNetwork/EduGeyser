/*
 * Copyright (c) 2026 GeyserMC and RealmsNetwork.
 */

package org.geysermc.geyser.session.auth;

import com.google.gson.Gson;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BedrockClientDataTest {
    @Test
    void readsTheLanDiscoveryNonceFromSignedClientData() {
        BedrockClientData data = new Gson().fromJson("{\"Nonce\":\"0123456789abcdef\"}", BedrockClientData.class);
        assertEquals("0123456789abcdef", data.getNonce());
    }
}
