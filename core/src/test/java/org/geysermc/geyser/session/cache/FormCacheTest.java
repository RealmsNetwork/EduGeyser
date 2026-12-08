/*
 * Copyright (c) 2026 RealmsNetwork.
 */

package org.geysermc.geyser.session.cache;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.geysermc.cumulus.form.NpcForm;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FormCacheTest {
    private static NpcForm validForm() {
        return NpcForm.builder()
                .title("Test")
                .content("Test NPC dialogue")
                .entity(UUID.randomUUID())
                .button("One")
                .button("Two")
                .build();
    }

    @Test
    void acceptsNpcFormsWithAtMostSixButtonsAndFiniteVectors() {
        NpcForm form = validForm();
        assertTrue(FormCache.validNpcForm(form));

        NpcForm sixButtons = NpcForm.builder()
                .title("Test")
                .content("Test")
                .entity(UUID.randomUUID())
                .button("1").button("2").button("3")
                .button("4").button("5").button("6")
                .build();
        assertTrue(FormCache.validNpcForm(sixButtons));
    }

    @Test
    void rejectsMissingEntityAndTooManyButtons() {
        NpcForm noEntity = NpcForm.builder()
                .title("Test")
                .content("Test")
                .button("One")
                .build();
        assertFalse(FormCache.validNpcForm(noEntity));

        NpcForm tooManyButtons = NpcForm.builder()
                .title("Test")
                .content("Test")
                .entity(UUID.randomUUID())
                .button("1").button("2").button("3").button("4")
                .button("5").button("6").button("7")
                .build();
        assertFalse(FormCache.validNpcForm(tooManyButtons));
    }

    @Test
    void serializesNpcDialogueActionsAndPortraitVectors() {
        NpcForm form = NpcForm.builder()
                .title("Test")
                .content("Test")
                .entity(UUID.randomUUID())
                .entityOffset(1, 2, 3)
                .entityScale(2, 3, 4)
                .button("Open")
                .button("Close")
                .build();

        JsonArray actions = JsonParser.parseString(FormCache.actionJson(form)).getAsJsonArray();
        assertEquals(2, actions.size());
        assertEquals("Open", actions.get(0).getAsJsonObject().get("button_name").getAsString());
        assertEquals("Close", actions.get(1).getAsJsonObject().get("button_name").getAsString());

        JsonObject data = JsonParser.parseString(FormCache.npcData(form)).getAsJsonObject();
        JsonObject offsets = data.getAsJsonObject("portrait_offsets");
        assertEquals(2, offsets.getAsJsonArray("scale").get(0).getAsFloat());
        assertEquals(4, offsets.getAsJsonArray("scale").get(2).getAsFloat());
        assertEquals(1, offsets.getAsJsonArray("translate").get(0).getAsFloat());
        assertEquals(3, offsets.getAsJsonArray("translate").get(2).getAsFloat());
        assertEquals(0, data.getAsJsonArray("skin_list").get(0).getAsJsonObject().get("variant").getAsInt());
    }

    @Test
    void rejectsNonFiniteOffsetsAndNonPositiveOrNonFiniteScales() {
        NpcForm invalidOffset = NpcForm.builder()
                .title("Test").content("Test").entity(UUID.randomUUID())
                .entityOffset(Float.NaN, 0, 0).build();
        assertFalse(FormCache.validNpcForm(invalidOffset));

        NpcForm zeroScale = NpcForm.builder()
                .title("Test").content("Test").entity(UUID.randomUUID())
                .entityScale(1, 0, 1).build();
        assertFalse(FormCache.validNpcForm(zeroScale));

        NpcForm infiniteScale = NpcForm.builder()
                .title("Test").content("Test").entity(UUID.randomUUID())
                .entityScale(1, Float.POSITIVE_INFINITY, 1).build();
        assertFalse(FormCache.validNpcForm(infiniteScale));
    }
}
