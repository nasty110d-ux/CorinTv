const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_corintv_123";
const BOB_UID = "bob_corintv_456";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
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

test("Unauthenticated users are blocked from all CorinTv collections", async () => {
  const db = testEnv.unauthenticatedContext().firestore();
  const now = new Date(Date.now() - 1000);
  await assertFails(db.collection("users").doc(ALICE_UID).collection("profiles").get());
  await assertFails(db.collection("users").doc(ALICE_UID).collection("watchlist").get());
  await assertFails(db.collection("users").doc(ALICE_UID).collection("progress").get());
  await assertFails(db.collection("users").doc(ALICE_UID).collection("sources").get());
  await assertFails(
    db.collection("users").doc(ALICE_UID).collection("profiles").doc("main").set({
      userId: ALICE_UID,
      name: "Guest",
      avatarKey: "coral_cinema",
      kidsMode: false,
      preferredAudioLang: "original",
      preferredSubLang: "en",
      autoDeleteHours: 48,
      createdAt: now,
      updatedAt: now,
    })
  );
});

test("Profiles: owner CRUD, partial update, shadow field & cross-user denial", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 10000);

  const profileRef = aliceDb.collection("users").doc(ALICE_UID).collection("profiles").doc("main_profile");
  await assertSucceeds(
    profileRef.set({
      userId: ALICE_UID,
      name: "Cinema Main",
      avatarKey: "coral_cinema",
      kidsMode: false,
      preferredAudioLang: "original",
      preferredSubLang: "en",
      autoDeleteHours: 48,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("profiles").get());

  await assertSucceeds(
    profileRef.update({
      name: "Midnight Viewer",
      autoDeleteHours: 72,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject immutable createdAt mutation
  await assertFails(
    profileRef.update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject shadow field injection
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("profiles").doc("shadow_1").set({
      userId: ALICE_UID,
      name: "Hacker",
      avatarKey: "coral_cinema",
      kidsMode: false,
      preferredAudioLang: "original",
      preferredSubLang: "en",
      autoDeleteHours: 48,
      isAdmin: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Reject future timestamp
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("profiles").doc("future_1").set({
      userId: ALICE_UID,
      name: "Future",
      avatarKey: "coral_cinema",
      kidsMode: false,
      preferredAudioLang: "original",
      preferredSubLang: "en",
      autoDeleteHours: 48,
      createdAt: new Date(Date.now() + 60000),
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // Reject cross-user read and write
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("profiles").doc("main_profile").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("profiles").get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("profiles").doc("main_profile").update({
      name: "Hijacked",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Watchlist & Progress: valid Kotlin payloads, status validation & ownership isolation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 10000);

  const watchRef = aliceDb.collection("users").doc(ALICE_UID).collection("watchlist").doc("main_anilist_16498");
  await assertSucceeds(
    watchRef.set({
      userId: ALICE_UID,
      profileId: "main_profile",
      mediaId: "anilist_16498",
      mediaType: "ANIME",
      title: "Attack on Titan",
      posterUrl: "https://example.com/poster.jpg",
      backdropUrl: "https://example.com/banner.jpg",
      year: "2013",
      rating: 8.5,
      trackingStatus: "WATCHING",
      favorite: true,
      episodesWatched: 5,
      totalEpisodes: 25,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    watchRef.update({
      trackingStatus: "COMPLETED",
      episodesWatched: 25,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject invalid tracking status enum
  await assertFails(
    watchRef.update({
      trackingStatus: "INVALID_STATUS",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Progress create & update
  const progRef = aliceDb.collection("users").doc(ALICE_UID).collection("progress").doc("main_anilist_16498");
  await assertSucceeds(
    progRef.set({
      userId: ALICE_UID,
      profileId: "main_profile",
      mediaId: "anilist_16498",
      mediaType: "ANIME",
      title: "Attack on Titan",
      episodeTitle: "Episode 5",
      posterUrl: "https://example.com/poster.jpg",
      backdropUrl: "https://example.com/banner.jpg",
      seasonNumber: 1,
      episodeNumber: 5,
      positionMs: 420000,
      durationMs: 1440000,
      streamUrl: "https://example.com/stream.m3u8",
      sourceLabel: "Cinemeta",
      completed: false,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    progRef.update({
      positionMs: 1300000,
      completed: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("progress").get());
});

test("Sources: Stremio add-on, IPTV M3U & Jellyfin CRUD with strict validation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);

  const srcRef = aliceDb.collection("users").doc(ALICE_UID).collection("sources").doc("cinemeta_addon");
  await assertSucceeds(
    srcRef.set({
      userId: ALICE_UID,
      name: "Cinemeta Movies & Series",
      sourceType: "STREMIO_ADDON",
      url: "https://v3-cinemeta.strem.io/manifest.json",
      description: "Official public catalog add-on",
      enabled: true,
      priority: 10,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    srcRef.update({
      enabled: false,
      priority: 20,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject unexpected @DocumentId 'id' field in payload
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("sources").doc("bad_source").set({
      id: "bad_source",
      userId: ALICE_UID,
      name: "Bad",
      sourceType: "IPTV_M3U",
      url: "https://example.com/list.m3u",
      description: "",
      enabled: true,
      priority: 1,
      createdAt: created,
      updatedAt: created,
    })
  );
});
