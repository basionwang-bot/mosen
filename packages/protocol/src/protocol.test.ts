import assert from "node:assert/strict";
import { describe, it } from "node:test";
import {
  buildDeviceTunnelUrl,
  parseSecureServerOrigin,
  parseServerMessage,
  USER_DEVICE_CONNECT_PATH,
} from "./index.js";

describe("@mosen/protocol", () => {
  it("accepts HTTPS and localhost loopback server URLs while rejecting cleartext remote HTTP", () => {
    const cloud = parseSecureServerOrigin("https://app.hermespet.cc/workspace");
    assert.equal(cloud.origin, "https://app.hermespet.cc");

    const local = buildDeviceTunnelUrl("http://127.0.0.1:8787");
    assert.equal(local.href, `ws://127.0.0.1:8787${USER_DEVICE_CONNECT_PATH}`);

    const remoteWss = buildDeviceTunnelUrl("https://app.hermespet.cc");
    assert.equal(remoteWss.href, `wss://app.hermespet.cc${USER_DEVICE_CONNECT_PATH}`);

    assert.throws(() => parseSecureServerOrigin("http://192.168.1.50:8787"), /HTTPS/);
    assert.throws(() => parseSecureServerOrigin("https://user:secret@example.com"), /credentials/);
  });

  it("parses execute, local CLI, DIY hook, and gadget approval messages strictly", () => {
    const cliMsg = parseServerMessage(
      JSON.stringify({
        type: "request",
        id: "req_01",
        request: {
          botId: "bot_architect",
          method: "runLocalCli",
          cli: { toolId: "claude", prompt: "Summarize uncommitted changes", readOnly: true },
        },
      }),
    );
    assert.equal(cliMsg.type, "request");
    assert.equal(cliMsg.request.method, "runLocalCli");

    const companionMsg = parseServerMessage(
      JSON.stringify({
        type: "companion-state",
        state: "approval-pending",
        approval: {
          approvalId: "apr_42",
          botName: "Release Partner",
          summary: "Push release tag v0.2.0 to origin",
          commandPreview: "git push origin v0.2.0",
          expiresAtIso: "2026-12-04T12:00:00Z",
        },
      }),
    );
    assert.equal(companionMsg.type, "companion-state");
    assert.equal(companionMsg.approval?.approvalId, "apr_42");

    assert.throws(
      () =>
        parseServerMessage(
          JSON.stringify({
            type: "request",
            id: "req_bad",
            request: { botId: "bot_1", method: "arbitraryEval" },
          }),
        ),
      /Unsupported host request method/,
    );
  });
});
