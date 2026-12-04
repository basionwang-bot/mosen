/**
 * Example DIY Homelab Node with Home Assistant Bridge (@mosen/node-sdk)
 *
 * Lets your Mosen AI partner read local room sensors quietly and (subject to your
 * Mosen approval rules) toggle smart lights or scenes on your LAN without exposing
 * Home Assistant to the public internet.
 */

import { defineToolHook, HookRegistry, MosenNodeClient } from "@mosen/node-sdk";

const haBaseUrl = (process.env.HA_BASE_URL ?? "http://homeassistant.local:8123").replace(
  /\/+$/,
  "",
);
const haToken = process.env.HA_LONG_LIVED_TOKEN ?? "";

const hooks = new HookRegistry();

hooks.register(
  defineToolHook({
    name: "ha-read-entity",
    description:
      "Read the current state and attributes of a local Home Assistant sensor or entity.",
    readOnly: true,
    async handler(input, { signal }) {
      const entityId = String(input.entityId ?? "").trim();
      if (!/^[a-z0-9_]+\.[a-z0-9_]+$/.test(entityId)) {
        throw new Error("Expected entityId in domain.object format (e.g. sensor.studio_temp).");
      }
      const res = await fetch(`${haBaseUrl}/api/states/${entityId}`, {
        headers: { authorization: `Bearer ${haToken}` },
        signal,
      });
      if (!res.ok) throw new Error(`Home Assistant returned HTTP ${res.status}`);
      return await res.json();
    },
  }),
);

hooks.register(
  defineToolHook({
    name: "ha-toggle-light",
    description: "Turn a local Home Assistant light entity on or off.",
    readOnly: false,
    async handler(input, { signal }) {
      const entityId = String(input.entityId ?? "").trim();
      const action = input.turnOn === false ? "turn_off" : "turn_on";
      if (!entityId.startsWith("light.")) {
        throw new Error("Only light.* entities are permitted by this hook.");
      }
      const res = await fetch(`${haBaseUrl}/api/services/light/${action}`, {
        method: "POST",
        headers: {
          authorization: `Bearer ${haToken}`,
          "content-type": "application/json",
        },
        body: JSON.stringify({ entity_id: entityId }),
        signal,
      });
      if (!res.ok) throw new Error(`Home Assistant service call failed: HTTP ${res.status}`);
      return { ok: true, entityId, action };
    },
  }),
);

const node = new MosenNodeClient({
  serverUrl: process.env.MOSEN_SERVER_URL ?? "https://app.hermespet.cc",
  token: process.env.MOSEN_DEVICE_TOKEN ?? "",
  workspaceRoot: process.env.MOSEN_WORKSPACE_ROOT ?? "/workspace",
  hooks,
  onConnectionChange(connected) {
    console.log(`[homelab-node] ${connected ? "Connected to Mosen" : "Disconnected"}`);
  },
});

node.start();
