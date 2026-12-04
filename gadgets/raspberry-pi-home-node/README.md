# Raspberry Pi / Homelab / NAS 24/7 Partner Node

Turn a **Raspberry Pi 4/5**, **Mac mini**, or **Synology / FnOS NAS** into an always-on local compute & smart-home bridge for your Mosen partners ([basion.wang/mosen](https://basion.wang/mosen/)).

- **Zero Port Forwarding**: Connects outbound over `wss://` to Mosen — your Home Assistant instance and LAN devices stay completely invisible to the public internet.
- **Custom DIY Tool Hooks**: Includes a ready-to-edit [hooks/home-assistant.mjs](./hooks/home-assistant.mjs) example built on `@mosen/node-sdk`.

## Quick Start with Docker Compose

1. Create a `.env` file alongside `docker-compose.yml`:

   ```env
   MOSEN_SERVER_URL=https://app.hermespet.cc
   MOSEN_DEVICE_TOKEN=msn_dev_replace_with_your_token
   HA_BASE_URL=http://homeassistant.local:8123
   HA_LONG_LIVED_TOKEN=replace_with_optional_ha_token
   ```
2. Launch the hardened non-root container:

   ```bash
   docker compose up -d
   ```
