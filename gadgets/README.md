# Mosen Hardware & Homelab DIY Kits

Give your persistent **Mosen** partners ([basion.wang/mosen](https://basion.wang/mosen/)) a physical presence on your desk or a 24/7 home inside your local network.

Every kit in `gadgets/` connects **outbound** over TLS (`wss://`) using a revocable, single-device token — zero router port-forwarding, zero exposed local webhooks, and full compatibility with Mosen's `Ask` / `Auto` human approval policies.

| Kit                                                           | Hardware Target                                     | Est. Build Cost  | What You Can Build                                                                                                                                                                        |
| :------------------------------------------------------------ | :-------------------------------------------------- | :--------------- | :---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **[esp32-approval-desk-buddy](./esp32-approval-desk-buddy/)** | ESP32-S3 + 1.69" IPS ST7789 + Mechanical Key Switch | ~¥59 / USD 9     | Animated Mosen desk companion that blinks, tracks live partner activity, previews pending risky commands, and lets you **slap a tactile mechanical switch** to approve or hold to reject. |
| **[raspberry-pi-home-node](./raspberry-pi-home-node/)**       | Raspberry Pi 4/5, Mac mini, Synology / FnOS NAS     | Existing Homelab | Always-on 24/7 local partner node with isolated workspace execution and a ready-to-customize **Home Assistant** local bridge hook.                                                        |

## Have a Cool Build?

Open a **[DIY Build Showcase](https://github.com/basionwang-bot/mosen/issues/new?template=diy_showcase.yml)** issue with photos, 3D-printable `.step` / `.3mf` enclosures, e-ink screen layouts, or custom `@mosen/node-sdk` hooks!
