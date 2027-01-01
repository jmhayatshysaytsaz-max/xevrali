import test from "node:test";
import assert from "node:assert/strict";
import { Client } from "@xmtp/node-sdk";

const backendUrl = process.env.XMTP_BACKEND_URL ?? "http://127.0.0.1:5050";
const delay = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

test("two identities share one inbox and exchange an encrypted DM with a second test user", async () => {
  const signerA = await Client.generateKeys();
  const signerB = await Client.generateKeys();
  const signerC = await Client.generateKeys();

  let clientA;
  let clientB;
  let clientC;

  try {
    clientA = await Client.create(signerA, {
      backend: { url: backendUrl },
      storage: { location: "inMemory" },
    });

    const identityB = await signerB.identity();
    const association = await clientA.unsafeAddAccountSignatureRequest(identityB, false);

    // Let the SDK validate and collect the new identity's signature first.
    // The existing member authorization is supplied by the already-open client context.
    await association.sign(signerB);
    await clientA.unsafeApplySignatureRequest(association);

    clientB = await Client.create(signerB, {
      backend: { url: backendUrl },
      storage: { location: "inMemory" },
    });

    assert.equal(
      clientB.inboxId,
      clientA.inboxId,
      "newly associated identity must resolve to the original inbox",
    );

    clientC = await Client.create(signerC, {
      backend: { url: backendUrl },
      storage: { location: "inMemory" },
    });
    assert.notEqual(clientC.inboxId, clientA.inboxId, "second synthetic user must have a separate inbox");

    const messageText = "GConnect XMTP PoC encrypted DM " + crypto.randomUUID();
    const outgoing = await clientC.conversations.createDm(clientA.inboxId);
    const messageId = await outgoing.sendText(messageText);

    const incoming = await clientA.conversations.createDm(clientC.inboxId);
    let received = [];
    for (let attempt = 0; attempt < 12; attempt += 1) {
      await incoming.sync();
      received = await incoming.messages({ limit: 20 });
      if (received.some((message) => message.id === messageId)) break;
      await delay(1_000);
    }

    const decoded = received.find((message) => message.id === messageId);
    assert.ok(decoded, "recipient must be able to decrypt and read the sent message");
    assert.equal(decoded.content.kind, "text");
    assert.equal(decoded.content.value, messageText);

    // The test intentionally prints only pass/fail, never signer or message payload data.
  } finally {
    await Promise.all(
      [clientC, clientB, clientA].filter(Boolean).map(async (client) => {
        await client.end();
      }),
    );
  }
});
