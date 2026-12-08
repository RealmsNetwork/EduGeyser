/*
 * Copyright (c) 2019-2022 GeyserMC. http://geysermc.org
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
 *
 * @author GeyserMC
 * @link https://github.com/GeyserMC/Geyser
 */

package org.geysermc.geyser.session.cache;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import lombok.RequiredArgsConstructor;
import org.cloudburstmc.protocol.bedrock.data.AttributeData;
import org.cloudburstmc.protocol.bedrock.data.NpcRequestType;
import org.cloudburstmc.protocol.bedrock.data.entity.EntityDataTypes;
import org.cloudburstmc.protocol.bedrock.packet.ClientboundCloseFormPacket;
import org.cloudburstmc.protocol.bedrock.packet.ModalFormRequestPacket;
import org.cloudburstmc.protocol.bedrock.packet.ModalFormResponsePacket;
import org.cloudburstmc.protocol.bedrock.packet.NpcDialoguePacket;
import org.cloudburstmc.protocol.bedrock.packet.NpcRequestPacket;
import org.cloudburstmc.protocol.bedrock.packet.UpdateAttributesPacket;
import org.geysermc.cumulus.form.Form;
import org.geysermc.cumulus.form.NpcForm;
import org.geysermc.cumulus.form.SimpleForm;
import org.geysermc.cumulus.form.impl.FormDefinitions;
import org.geysermc.geyser.GeyserImpl;
import org.geysermc.geyser.entity.attribute.GeyserAttributeType;
import org.geysermc.geyser.entity.type.Entity;
import org.geysermc.geyser.entity.type.LivingEntity;
import org.geysermc.geyser.session.GeyserSession;

import java.util.Collections;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

@RequiredArgsConstructor
public class FormCache {
    /**
     * The magnitude of this doesn't actually matter, but it must be negative so that
     * BedrockNetworkStackLatencyTranslator can detect the hack.
     */
    private static final long MAGIC_FORM_IMAGE_HACK_TIMESTAMP = -1234567890L;
    /**
     * Shortest intervals between settings form builds and container close resends
     */
    private static final long SETTINGS_REQUEST_COOLDOWN_MILLIS = 1000;
    private static final long CONTAINER_CLOSE_RESEND_COOLDOWN_MILLIS = 500;

    private final FormDefinitions formDefinitions = FormDefinitions.instance();
    private final AtomicInteger formIdCounter = new AtomicInteger(0);
    private final Int2ObjectMap<Form> forms = new Int2ObjectOpenHashMap<>();
    private final GeyserSession session;
    private long lastSettingsRequest;
    private long lastContainerCloseResend;
    private long activeNpcId;
    private int activeNpcFormId = -1;

    public boolean hasNpcFormOpen() {
        return activeNpcFormId >= 0 && forms.get(activeNpcFormId) instanceof NpcForm;
    }

    public boolean hasFormOpen() {
        // If forms is empty it implies that there are no forms to show
        // so technically this returns "has forms to show" or "has open"
        // Forms are only queued in specific circumstances, such as waiting on
        // previous inventories to close
        return !forms.isEmpty();
    }

    public int addForm(Form form) {
        int formId = formIdCounter.getAndIncrement();
        forms.put(formId, form);
        return formId;
    }

    public void showForm(Form form) {
        int formId = addForm(form);

        if (session.getUpstream().isInitialized()) {
            sendForm(formId, form);
        }
    }

    private void sendForm(int formId, Form form) {
        if (!(form instanceof NpcForm) && activeNpcFormId >= 0) {
            dismissActiveNpcForm();
        }
        if (form instanceof NpcForm npcForm) {
            sendNpcForm(formId, npcForm);
            return;
        }

        String jsonData = formDefinitions.codecFor(form).jsonData(form);
        ModalFormRequestPacket formRequestPacket = new ModalFormRequestPacket();
        formRequestPacket.setFormId(formId);
        formRequestPacket.setFormData(jsonData);
        session.sendUpstreamPacket(formRequestPacket);

        // Hack to fix the (url) image loading bug
        if (form instanceof SimpleForm) {
            // Two delays:
            // First, 500ms, before we send the network stack latency packet
            session.scheduleInEventLoop(() -> session.sendNetworkLatencyStackPacket(MAGIC_FORM_IMAGE_HACK_TIMESTAMP, false, () -> {
                    // Then, wait 500ms after we receive the response, then update attributes to get the image to show
                    session.scheduleInEventLoop(() -> {
                        // Hack to fix the url image loading bug
                        UpdateAttributesPacket attributesPacket = new UpdateAttributesPacket();
                        attributesPacket.setRuntimeEntityId(session.getPlayerEntity().geyserId());

                        AttributeData attribute = session.getPlayerEntity().getAttributes().get(GeyserAttributeType.EXPERIENCE_LEVEL);
                        if (attribute != null) {
                            attributesPacket.setAttributes(Collections.singletonList(attribute));
                        } else {
                            attributesPacket.setAttributes(Collections.singletonList(GeyserAttributeType.EXPERIENCE_LEVEL.getAttribute(0)));
                        }

                        session.sendUpstreamPacket(attributesPacket);
                    }, 500, TimeUnit.MILLISECONDS);
                }), 500, TimeUnit.MILLISECONDS);
        }
    }

    private void sendNpcForm(int formId, NpcForm form) {
        if (activeNpcFormId >= 0 && activeNpcFormId != formId) {
            dismissActiveNpcForm();
        }
        if (!validNpcForm(form)) {
            rejectNpcForm(formId, form, "NPC forms require an entity, at most six buttons, and finite offsets with positive finite scales");
            return;
        }

        Entity entity = session.entities().byUuid(form.entityUUID());
        if (!(entity instanceof LivingEntity)) {
            rejectNpcForm(formId, form, "NPC form entity was not found or is not a living entity");
            return;
        }

        entity.getMetadata().put(EntityDataTypes.HAS_NPC, true);
        entity.getMetadata().put(EntityDataTypes.NPC_DATA, npcData(form));
        entity.updateBedrockMetadata();

        activeNpcId = entity.geyserId();
        activeNpcFormId = formId;

        NpcDialoguePacket packet = new NpcDialoguePacket();
        packet.setNpcName(form.title());
        packet.setDialogue(form.content());
        packet.setSceneName(Integer.toString(formId));
        packet.setAction(NpcDialoguePacket.Action.OPEN);
        packet.setUniqueEntityId(activeNpcId);
        packet.setActionJson(actionJson(form));

        // Bedrock needs the entity metadata before it can open the dialogue.
        session.scheduleInEventLoop(() -> {
            if (forms.get(formId) != form || activeNpcFormId != formId) {
                return;
            }
            session.sendAdventureSettings();
            session.sendUpstreamPacket(packet);
        }, 200, TimeUnit.MILLISECONDS);
    }

    static boolean validNpcForm(NpcForm form) {
        return form.entityUUID() != null && form.buttons() != null
                && form.buttons().stream().filter(Objects::nonNull).count() <= 6
                && finiteVector(form.entityOffset(), false) && finiteVector(form.entityScale(), true);
    }

    private static boolean finiteVector(org.cloudburstmc.math.vector.Vector3f vector, boolean positive) {
        return vector != null && Float.isFinite(vector.getX()) && Float.isFinite(vector.getY()) && Float.isFinite(vector.getZ())
                && (!positive || vector.getX() > 0 && vector.getY() > 0 && vector.getZ() > 0);
    }

    static String actionJson(NpcForm form) {
        JsonArray actions = new JsonArray();
        for (String button : form.buttons()) {
            if (button == null) {
                continue;
            }
            JsonObject action = new JsonObject();
            action.addProperty("button_name", button);
            action.add("data", new JsonArray());
            action.addProperty("mode", 0);
            action.addProperty("text", "");
            action.addProperty("type", 1);
            actions.add(action);
        }
        return actions.toString();
    }

    static String npcData(NpcForm form) {
        JsonObject data = new JsonObject();
        JsonObject offsets = new JsonObject();
        offsets.add("scale", vectorJson(form.entityScale()));
        offsets.add("translate", vectorJson(form.entityOffset()));
        data.add("portrait_offsets", offsets);

        JsonArray skins = new JsonArray();
        JsonObject skin = new JsonObject();
        skin.addProperty("variant", 0);
        skins.add(skin);
        data.add("skin_list", skins);
        return data.toString();
    }

    private static JsonArray vectorJson(org.cloudburstmc.math.vector.Vector3f vector) {
        JsonArray array = new JsonArray();
        array.add(vector.getX());
        array.add(vector.getY());
        array.add(vector.getZ());
        return array;
    }

    private void rejectNpcForm(int formId, Form form, String reason) {
        forms.remove(formId);
        GeyserImpl.getInstance().getLogger().warning("Could not open NPC form: " + reason);
        try {
            formDefinitions.definitionFor(form).handleFormResponse(form, "");
        } catch (Exception e) {
            GeyserImpl.getInstance().getLogger().error("Error while rejecting NPC form!", e);
        }
    }

    private void dismissActiveNpcForm() {
        if (activeNpcFormId < 0) {
            return;
        }
        Form previous = forms.remove(activeNpcFormId);
        closeNpcDialogue();
        if (previous != null) {
            try {
                formDefinitions.definitionFor(previous).handleFormResponse(previous, "");
            } catch (Exception e) {
                GeyserImpl.getInstance().getLogger().error("Error while closing replaced NPC form!", e);
            }
        }
    }

    private void closeNpcDialogue() {
        if (activeNpcFormId < 0) {
            return;
        }
        NpcDialoguePacket packet = new NpcDialoguePacket();
        packet.setAction(NpcDialoguePacket.Action.CLOSE);
        packet.setSceneName(Integer.toString(activeNpcFormId));
        packet.setDialogue("");
        packet.setActionJson("");
        packet.setNpcName("");
        packet.setUniqueEntityId(activeNpcId);
        session.sendUpstreamPacket(packet);
        activeNpcId = 0;
        activeNpcFormId = -1;
        session.sendAdventureSettings();
    }

    public void handleResponse(NpcRequestPacket response) {
        if (response.getRequestType() != NpcRequestType.EXECUTE_COMMAND_ACTION) {
            return;
        }

        final int formId;
        try {
            formId = Integer.parseInt(response.getSceneName());
        } catch (NumberFormatException e) {
            GeyserImpl.getInstance().getLogger().debug("Ignoring NPC response with an invalid scene name");
            return;
        }

        Form form = forms.get(formId);
        if (!(form instanceof NpcForm) || formId != activeNpcFormId) {
            return;
        }

        forms.remove(formId);
        closeNpcDialogue();
        try {
            formDefinitions.definitionFor(form).handleFormResponse(form, Integer.toString(response.getActionType()));
        } catch (Exception e) {
            GeyserImpl.getInstance().getLogger().error("Error while processing NPC form response!", e);
        }
    }

    /**
     * @return whether a settings form may be built for a request now
     */
    public boolean allowSettingsRequest() {
        long now = System.currentTimeMillis();
        if (now - lastSettingsRequest < SETTINGS_REQUEST_COOLDOWN_MILLIS) {
            return false;
        }
        lastSettingsRequest = now;
        return true;
    }

    /**
     * Resends pending forms after the client closed a container, which would have hidden them.
     */
    public void resendAfterContainerClose() {
        long now = System.currentTimeMillis();
        if (forms.isEmpty() || now - lastContainerCloseResend < CONTAINER_CLOSE_RESEND_COOLDOWN_MILLIS) {
            return;
        }
        lastContainerCloseResend = now;
        resendAllForms();
    }

    public void resendAllForms() {
        for (Int2ObjectMap.Entry<Form> entry : forms.int2ObjectEntrySet()) {
            sendForm(entry.getIntKey(), entry.getValue());
        }
    }

    public void handleResponse(ModalFormResponsePacket response) {
        Form form = forms.remove(response.getFormId());
        if (form == null) {
            return;
        }

        try {
            formDefinitions.definitionFor(form)
                    .handleFormResponse(form, response.getFormData());
        } catch (Exception e) {
            GeyserImpl.getInstance().getLogger().error("Error while processing form response!", e);
        }
    }

    public void closeForms() {
        if (!this.forms.isEmpty()) {
            // Copy them to ensure any response handler's sent form isn't instantly cleared
            Int2ObjectMap<Form> copy = new Int2ObjectOpenHashMap<>(this.forms);
            this.forms.clear();
            // Now close any active NPC dialogue and modal form.
            closeNpcDialogue();
            session.sendUpstreamPacket(new ClientboundCloseFormPacket());

            for (Form form : copy.values()) {
                try {
                    formDefinitions.definitionFor(form).handleFormResponse(form, "");
                } catch (Exception e) {
                    GeyserImpl.getInstance().getLogger().error("Error while closing form!", e);
                }
            }
        }
    }
}
