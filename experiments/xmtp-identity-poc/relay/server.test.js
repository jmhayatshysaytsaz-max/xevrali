import test from "node:test";
import assert from "node:assert/strict";
import { createRelayServer } from "./server.js";

const challenge = {
  backendId: "com.bahramdigital.gconnect.xmtp-poc",
  inboxId: "test-inbox-id-123456789",
  newIdentity: "0x1111111111111111111111111111111111111111",
  signatureText: "XMTP test signature request text",
  existingMemberSignatureHex: "a".repeat(130),
};

async function withServer(run) {
  const server = createRelayServer();
  await new Promise((resolve) => server.listen(0, "127.0.0.1", resolve));
  const address = server.address();
  const baseUrl = `http://127.0.0.1:${address.port}`;
  try {
    await run(baseUrl);
  } finally {
    await new Promise((resolve) => server.close(resolve));
  }
}

test("one-time pairing transfers only the new member public signature", async () => {
  await withServer(async (baseUrl) => {
    const createdResponse = await fetch(`${baseUrl}/v1/pairings`, {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: JSON.stringify(challenge),
    });
    assert.equal(createdResponse.status, 201);
    const created = await createdResponse.json();

    const challengeResponse = await fetch(`${baseUrl}/v1/pairings/${created.pairingId}`, {
      headers: { authorization: `Bearer ${created.qr.joinToken}` },
    });
    assert.equal(challengeResponse.status, 200);
    const returned = await challengeResponse.json();
    assert.equal(returned.requestDigest, created.requestDigest);
    assert.deepEqual(returned.challenge, challenge);

    const badToken = await fetch(`${baseUrl}/v1/pairings/${created.pairingId}`, {
      headers: { authorization: `Bearer ${"x".repeat(43)}` },
    });
    assert.equal(badToken.status, 403);

    const signatureResponse = await fetch(`${baseUrl}/v1/pairings/${created.pairingId}/signature`, {
      method: "POST",
      headers: {
        authorization: `Bearer ${created.qr.joinToken}`,
        "content-type": "application/json",
      },
      body: JSON.stringify({
        requestDigest: created.requestDigest,
        signerIdentity: challenge.newIdentity,
        signatureHex: "b".repeat(130),
      }),
    });
    assert.equal(signatureResponse.status, 202);

    const resultResponse = await fetch(`${baseUrl}/v1/pairings/${created.pairingId}/result`, {
      headers: { authorization: `Bearer ${created.ownerToken}` },
    });
    assert.equal(resultResponse.status, 200);
    const result = await resultResponse.json();
    assert.equal(result.newMemberSignatureHex, "b".repeat(130));

    const consumeResponse = await fetch(`${baseUrl}/v1/pairings/${created.pairingId}/consume`, {
      method: "POST",
      headers: {
        authorization: `Bearer ${created.ownerToken}`,
        "content-type": "application/json",
      },
      body: JSON.stringify({ requestDigest: created.requestDigest }),
    });
    assert.equal(consumeResponse.status, 200);
    assert.equal((await consumeResponse.json()).consumed, true);

    const replay = await fetch(`${baseUrl}/v1/pairings/${created.pairingId}`, {
      headers: { authorization: `Bearer ${created.qr.joinToken}` },
    });
    assert.equal(replay.status, 410);
  });
});

test("expired pairings cannot be read or consumed", async () => {
  let clock = 1_000_000;
  const server = createRelayServer({ now: () => clock });
  await new Promise((resolve) => server.listen(0, "127.0.0.1", resolve));
  const baseUrl = `http://127.0.0.1:${server.address().port}`;
  try {
    const response = await fetch(`${baseUrl}/v1/pairings`, {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: JSON.stringify(challenge),
    });
    const created = await response.json();
    clock += 121_000;
    const expired = await fetch(`${baseUrl}/v1/pairings/${created.pairingId}`, {
      headers: { authorization: `Bearer ${created.qr.joinToken}` },
    });
    assert.equal(expired.status, 410);
  } finally {
    await new Promise((resolve) => server.close(resolve));
  }
});
