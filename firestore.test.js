const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require('@firebase/rules-unit-testing');
const { test, describe, before, after, beforeEach } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');

const PROJECT_ID = process.env.GCP_PROJECT || 'demo-no-project';
const ALICE_UID = 'alice_123';
const BOB_UID = 'bob_456';

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || '127.0.0.1:8085'
).split(':');
const emulatorPort = parseInt(emulatorPortStr, 10);

let testEnv;

before(async () => {
  const rules = fs.readFileSync('./firestore.rules', 'utf8');
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

function dbForUser(uid) {
  return testEnv.authenticatedContext(uid).firestore();
}

function dbUnauthenticated() {
  return testEnv.unauthenticatedContext().firestore();
}

describe('ScreenBubbleAI Firestore Security Rules', () => {
  test('denies unauthenticated access to profiles, chatMessages, and unknown paths', async () => {
    const anonDb = dbUnauthenticated();
    const past = new Date(Date.now() - 1000);

    await assertFails(anonDb.collection('users').doc(ALICE_UID).get());
    await assertFails(
      anonDb.collection('users').doc(ALICE_UID).set({
        displayName: 'Alice',
        email: 'alice@example.com',
        photoUrl: '',
        createdAt: past,
        updatedAt: past,
      }),
    );
    await assertFails(
      anonDb.collection('users').doc(ALICE_UID).collection('chatMessages').get(),
    );
    await assertFails(anonDb.collection('randomCollection').doc('doc1').get());
  });

  test('owner can create, read, and update their user profile while cross-user access is denied', async () => {
    const aliceDb = dbForUser(ALICE_UID);
    const bobDb = dbForUser(BOB_UID);
    const created = new Date(Date.now() - 10000);

    await assertSucceeds(
      aliceDb.collection('users').doc(ALICE_UID).set({
        displayName: 'Alice Putra',
        email: 'alice@example.com',
        photoUrl: 'https://example.com/a.png',
        createdAt: created,
        updatedAt: created,
      }),
    );

    await assertSucceeds(aliceDb.collection('users').doc(ALICE_UID).get());
    await assertSucceeds(
      aliceDb.collection('users').doc(ALICE_UID).update({
        displayName: 'Alice Updated',
        updatedAt: new Date(Date.now() - 1000),
      }),
    );

    // Cross-user read, update, and delete blocked
    await assertFails(bobDb.collection('users').doc(ALICE_UID).get());
    await assertFails(
      bobDb.collection('users').doc(ALICE_UID).update({
        displayName: 'Hijacked',
        updatedAt: new Date(Date.now() - 1000),
      }),
    );
    await assertFails(bobDb.collection('users').doc(ALICE_UID).delete());
  });

  test('rejects invalid profile payloads, extra fields, and immutable createdAt tampering', async () => {
    const aliceDb = dbForUser(ALICE_UID);
    const past = new Date(Date.now() - 10000);

    // Empty displayName rejected
    await assertFails(
      aliceDb.collection('users').doc(ALICE_UID).set({
        displayName: '',
        email: 'alice@example.com',
        photoUrl: '',
        createdAt: past,
        updatedAt: past,
      }),
    );

    // Extra unknown field rejected
    await assertFails(
      aliceDb.collection('users').doc(ALICE_UID).set({
        displayName: 'Alice',
        email: 'alice@example.com',
        photoUrl: '',
        role: 'admin',
        createdAt: past,
        updatedAt: past,
      }),
    );

    // Future createdAt timestamp rejected
    await assertFails(
      aliceDb.collection('users').doc(ALICE_UID).set({
        displayName: 'Alice',
        email: 'alice@example.com',
        photoUrl: '',
        createdAt: new Date(Date.now() + 60000),
        updatedAt: past,
      }),
    );

    // Create valid profile, then attempt to mutate createdAt on update -> rejected
    await assertSucceeds(
      aliceDb.collection('users').doc(ALICE_UID).set({
        displayName: 'Alice',
        email: 'alice@example.com',
        photoUrl: '',
        createdAt: past,
        updatedAt: past,
      }),
    );

    await assertFails(
      aliceDb.collection('users').doc(ALICE_UID).update({
        createdAt: new Date(Date.now() - 500),
        updatedAt: new Date(Date.now() - 500),
      }),
    );
  });

  test('owner can create, query, update, and delete chatMessages while cross-user & malformed payloads fail', async () => {
    const aliceDb = dbForUser(ALICE_UID);
    const bobDb = dbForUser(BOB_UID);
    const aliceMessagesCol = aliceDb
      .collection('users')
      .doc(ALICE_UID)
      .collection('chatMessages');
    const t1 = new Date(Date.now() - 5000);
    const t2 = new Date(Date.now() - 2000);

    // Valid USER prompt from OVERLAY (mirrors Kotlin Map payload without @DocumentId "id")
    const createdRef = await assertSucceeds(
      aliceMessagesCol.add({
        userId: ALICE_UID,
        sender: 'USER',
        text: 'Scroll TikTok ke atas',
        actionBadge: '',
        source: 'OVERLAY',
        createdAt: t1,
      }),
    );

    // Valid AI reply with actionBadge
    await assertSucceeds(
      aliceMessagesCol.add({
        userId: ALICE_UID,
        sender: 'AI',
        text: 'Siap, saya geser ke video berikutnya.',
        actionBadge: 'swipe(up)',
        source: 'OVERLAY',
        createdAt: t2,
      }),
    );

    // Real-time ordered query matching Kotlin ChatHistoryRepository
    const snap = await assertSucceeds(
      aliceMessagesCol.orderBy('createdAt', 'asc').limitToLast(60).get(),
    );
    assert.equal(snap.size, 2);

    // Owner can update text/actionBadge
    await assertSucceeds(
      createdRef.update({
        actionBadge: 'tapAt(500, 900)',
      }),
    );

    // Reject spoofed userId, invalid sender, empty text, or unexpected "id" key
    await assertFails(
      aliceMessagesCol.add({
        userId: BOB_UID,
        sender: 'USER',
        text: 'Spoof',
        actionBadge: '',
        source: 'APP',
        createdAt: t1,
      }),
    );
    await assertFails(
      aliceMessagesCol.add({
        userId: ALICE_UID,
        sender: 'ADMIN',
        text: 'Bad sender',
        actionBadge: '',
        source: 'APP',
        createdAt: t1,
      }),
    );
    await assertFails(
      aliceMessagesCol.add({
        userId: ALICE_UID,
        sender: 'USER',
        text: '',
        actionBadge: '',
        source: 'APP',
        createdAt: t1,
      }),
    );
    await assertFails(
      aliceMessagesCol.add({
        id: 'forbidden_id_key',
        userId: ALICE_UID,
        sender: 'USER',
        text: 'Hello',
        actionBadge: '',
        source: 'APP',
        createdAt: t1,
      }),
    );

    // Cross-user read/create/delete denied
    await assertFails(
      bobDb.collection('users').doc(ALICE_UID).collection('chatMessages').get(),
    );
    await assertFails(
      bobDb.collection('users').doc(ALICE_UID).collection('chatMessages').add({
        userId: ALICE_UID,
        sender: 'USER',
        text: 'Injected',
        actionBadge: '',
        source: 'APP',
        createdAt: t1,
      }),
    );
    await assertFails(
      bobDb
        .collection('users')
        .doc(ALICE_UID)
        .collection('chatMessages')
        .doc(createdRef.id)
        .delete(),
    );

    // Owner can delete their message (for Reset chat)
    await assertSucceeds(createdRef.delete());
  });
});
