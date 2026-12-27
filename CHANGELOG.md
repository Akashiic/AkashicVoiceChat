# Changelog

Format follows [Keep a Changelog](https://keepachangelog.com/). No stable release exists; entries describe **candidates and checkpoints**, each with the evidence that backs it. Hashes refer to the Forge JAR (full tables in [`docs/VERSIONING_AND_PROVENANCE.md`](docs/VERSIONING_AND_PROVENANCE.md)).

## [Unreleased]

### Fixed
- Voice no longer stops while other mods run at the end of a tick or while Minecraft loads a sound. Both held the lock that voice shares with the game, and stalls from 100 ms on were heard as gaps. On LWJGL 3 with OpenAL Soft, the runtime of TEOF 7.9, voice now plays without that lock; elsewhere nothing changes. Delay left by a stall is caught up by playing 1% faster. Evidence: AUTOMATED (simulated game: 35% of the voice lost before with a 500 ms stall per second, 0 now; `OpenAlTeardownSmoke`). In game: to be checked. See [audio recovery](docs/AUDIO_RECOVERY.md).
- `/avstats` has a sound output line. Frames that were lost after decoding did not appear in any counter.
- Without AkashicMixer, a lost or changed headset moves the sound engine to the default output instead of restarting it, when OpenAL can.
- A microphone opened through OpenAL survives a restart of the sound engine on LWJGL 3 and is always closed. A restart by another mod used to leave it open.
- A driver without a free sound source writes one log entry every 30 seconds instead of 50 per second.
- Voices no longer echo under trees, on porches, in houses or in tunnels. The old test called almost any covered place a cave. Reverb now needs a space that is closed, large and reverberant for a full second. Evidence: AUTOMATED; not heard in game yet. See [environmental acoustics](docs/ENVIRONMENTAL_ACOUSTICS.md).
- Reverb no longer drowns distant voices. It now fades with the voice, and its level is limited by speech clarity.
- 3D voice: the mod no longer overwrites Minecraft's OpenAL listener 20 times per second, which fought the game's own position for every sound. Voices follow the picture frame by frame, keep left and right when the listener looks straight up or down, come from the mouth instead of the feet, and no longer jump from ear to ear at close range. Evidence: AUTOMATED, with recordings of the OpenAL library of TEOF 7.9. In game: to be checked. See [3D voice](docs/SPATIAL_VOICE.md).
- A voice fades out over the last fifth of the server's radius instead of being cut. The direct server now tells current clients its radius; older clients receive the same frames as before.
- Incoming voice is now played on a clock instead of one packet per packet received. The jitter buffer had no real cushion, so uneven arrival was heard as stutter, and every talk spurt had a short gap near its end. Each talker now starts after 60 to 100 ms of prebuffer, depending on measured jitter; a backlog left by a network stall is trimmed. Evidence: AUTOMATED (synthetic network); in game: to be checked.
- Voice activation no longer clips the beginnings and ends of words, and releasing push to talk no longer drops the last syllable. New client keys `voiceActivationTailMs=400`, `voiceActivationPreRollMs=40` (adds that much delay in voice activation) and `pttReleaseTailMs=100`; 0 in all three restores the old behavior. Mute, mode change and reconnect still cut the microphone at once. Existing keys are unchanged. Evidence: AUTOMATED; in game: to be checked.
- A client without a working microphone tried to open one every three seconds for the whole session. Each OpenAL attempt held Minecraft's sound lock, so a slow driver could freeze the game again and again. The search now waits 3 to 60 seconds between attempts, and a failed OpenAL attempt pauses OpenAL for 2 to 10 minutes. Evidence: AUTOMATED with scripted devices; the reported computer has not tested this build.
- Opening a microphone no longer blocks the threads that draw the game or move voice. A device that opens but sends nothing for five seconds is replaced.
- The microphone screens no longer erase a saved microphone that is unplugged or has a new USB port number.

Full audit of client, server, network, groups, configuration, screens and Gateway (2026-12-27). Evidence: AUTOMATED (all QA programs of the mod, 156 platform tests), plus a client and a server on Java 21 that authenticated. With players: to be checked.

- **Gateway and agent links.** A burst no longer overflows the queue of 256 messages and loses voice. One frame becomes one message per listener, so 17 players talking at once are 272 messages every 20 ms. More than 128 players on one backend no longer close and reopen the link forever. Audio older than half a second is dropped instead of delaying what is said now, and resets are never dropped. A failed connection attempt no longer leaves a thread behind.
- **Mute after reconnecting.** The server announces a player who reconnects, and a listener who misses it recognizes the new session after four packets. Before, that player could stay unheard until the old frame number was reached again.
- **Threads that ended for the whole session.** A closed session no longer ends the thread that sends keepalives and plays voices, one socket error no longer ends the Gateway's receive loop, and a full LWJGL 3 stack no longer ends the audio thread (#17).
- **Lost packets.** The replay window is 1,024 packets instead of 64, which refused valid packets 43 ms late with thirty voices. The UDP buffers of client, server and Gateway hold a burst.
- **Microphone.** A gain above 1 is limited instead of cut off, which was heard as crackling. JavaSound frames leave as soon as they are complete instead of late and in pairs, and the device buffer survives a pause of 240 ms. A microphone that fails to open is closed.
- **Groups.** Who shares a group is read from an immutable index. The UDP thread used to walk lists that the server thread was changing. A group whose owner leaves gets a new owner. Names lose control characters and color codes and hold 48 characters at most. The roster of a player who logs out is up to date, and offline members show their name.
- **Configuration.** Values outside the limits, unknown words, capital letters and spaces no longer turn into broken settings. Saving no longer erases the comments of the file.
- **Bootstrap.** A client on a server without the mod asks less and less often, and a failed connection is tried again.
- The missing `modern_fonts.json` that NecroTempus reported on every launch (#6).

Open issues of the register (2026-12-27). Evidence: AUTOMATED, plus a development client and server (LIVE-OBSERVED).

- **Voice after changing servers (#4).** The client reconnects as soon as it joins the other server. It used to wait 8 seconds for the old server's timeout and up to 6 more for a handshake that could not work.
- **Group requests (#8)** run on the server thread. The network threads used to change the groups that a world save or a login was reading, which could end the server or disconnect a player. One request per player and tick is served, and 16 may wait.
- **Android (#18).** `captureBackend=javasound` from a modpack no longer keeps a phone from its only microphone, a Java without `javax.sound` no longer stops the search, and an empty OpenAL device list no longer prevents the attempt. The player is told once to allow the microphone for the launcher. On a phone: to be checked.

### Changed
- Volume and mute of other players are kept between sessions, in `config/akashicvoicechat-players.txt`.
- The first settings screen has noise reduction and automatic gain. The old high-pass filter (`noiseSuppression`, unchanged) is under Quality.
- The mod is Java 21 (class major 65) and no longer loads on Java 8. TEOF 7.9 already refuses to start on anything older. Wire protocol, channel, permissions and configuration are unchanged, so old and new clients and servers still talk to each other. Evidence: BUILD + AUTOMATED (58 of 58 QA programs on Java 21, the OpenAL ones on LWJGL 3.4.3 with lwjgl3ify 3.1.2). In game: to be checked.
- `captureBackend=auto` finds a microphone by itself: the selected one, the system default (JavaSound, then OpenAL), then other real devices. It follows devices as they are plugged in and returns to the selected one. It never picks Stereo Mix or an audio cable by name, and it ignores the system default when nothing else exists. A computer that has other devices and still uses one of them as its default keeps that default. `captureBackend=javasound` searches the same way without OpenAL. Modpacks should ship `selectedMicMixer` empty. See [audio recovery](docs/AUDIO_RECOVERY.md).
- Jade now covers all ten voice submenus. Brisa and Gelo icons scale up to 128 × 128 pixels per icon. Push-to-talk defaults to X and preserves saved bindings.
- Voice playback follows the optional AkashicMixer voice channel and coordinates OpenAL recovery during device changes. Physical headset testing remains pending. See [audio recovery](docs/AUDIO_RECOVERY.md).
- AkashicVoiceChat now uses `dev.akashic.voicechat`, branded packets and JARs, new plugin IDs, and a shared channel and authentication namespace. Follow the [migration guide](docs/MIGRATION.md) for the coordinated upgrade.

### Added
- Noise reduction for the microphone (`client.noiseReduction`, on by default): RNNoise 0.2 ported to Java, without a native library. Clean microphones keep their sound. Adds 20 ms of delay and about 2.8 MB to the JAR. Evidence: AUTOMATED; in game: to be checked. See [microphone](docs/MICROPHONE.md).
- Automatic gain (`client.automaticGain`) in front of the limiter. On by default, but off where the file already has a `microphoneAmplification` other than 1.0.
- The microphone test plays your voice as others hear it, after the processing and the codec, says what is wrong with it, and stops on feedback.
- `/avvoice status|mute|unmute|check` (permission level 3) for servers that run the voice by themselves, with the words and the rules of the Gateway's command. Mutes are saved with the world (#8).
- Every jar knows its source (#2): the hash of the exact source tree, uncommitted files included, and the date of the commit are in the start log, `/avdebug` and `/avstats`, and in `akashicvoicechat-build.properties` inside the jar. `-PrequireClean` refuses to build changed sources; the CI uses it.
- Settings of the time when the mod was named AkashicVoice are brought over by themselves when the new ones are missing: `config/akashicvoice.cfg`, the keys in `options.txt` and the groups of the world. The old files stay as they are.
- `client.distanceCurve`: `natural` (default, the loudness by distance the mod always had) or `clear` (distant speech stays louder).
- Lost voice packets are recovered. While a connection loses packets, its receiver asks for earlier frames to be repeated inside later packets, and they are played in their place without added delay. A connection without loss sends exactly what it sent before. Client, direct server and Gateway negotiate it; old and new versions still work together. New key `voice.lossRecovery=true`. `/avstats` shows recovered frames and the measured loss. Evidence: AUTOMATED (5 % isolated loss: 4.93 % of the frames missing before, 0.01 % after, synthetic network); in game: to be checked. See [loss recovery](docs/LOSS_RECOVERY.md).
- `/avstats`, a client command with playback counters in total and per talker: frames played, concealed, late, dropped to catch up, duplicates, resyncs, interruptions, buffer and jitter.
- GitHub Actions builds the mod and the platform modules and runs every QA program on each pull request.
- Walls soften the voices behind them (`voiceOcclusion`), with a cap that keeps speech understandable. Speakers under water sound muffled too.
- An Ambience button in the voice settings: off, subtle, natural or cinematic (`acousticIntensity`). `environmentalAcoustics=false` still turns everything off.
- Repository consolidation (2026-10-04): upstream ProxyChat history completed, uncommitted active tree snapshotted (`ee8920f`), RC7 source imported (`26023d4`), evidence archive (`docs/evidence/`), operator tooling (`tools/homologation/rc7-v3.8/`), project documentation, issue register.
- [`docs/FIELD_EVIDENCE_2026-10.md`](docs/FIELD_EVIDENCE_2026-10.md): first analysis of real client logs.

### Known issues (open, see GitHub issues)
- OpenAL natives unlinked after a Minecraft sound-system reload: mic thread, per-frame playback and EFX probe fail (#3).
- Voice-server timeouts around backend transfers in direct mode (#4); hot-plug recovery events in ordinary sessions (#5).
- Shared version label across RC builds (#2).
- Android device runs: no capture backend could open a microphone (#18); RC7 output-health poll can kill the playback thread on an LWJGL 3 runtime (`MemoryStack` overflow) (#17).
- Closed on 2026-12-27: #7 (code audit, the playback buffer pool is bounded) and #15 (CI builds and tests committed source).
- Closed on 2026-12-27: #2, #4 and #8 (PR 30) and #6 (PR 27).
- The live tests are one checklist, #1. #3, #5, #9 to #14, #16 and #17 were closed into it; no gate passed.

## [RC7] — 2026-09-17 — `AV-PREMIUM-HARDENING-RC7-20260917-58` — `c0f9d86c…`
Installed in the Technic client. Automated gates PASS; live gates open.
### Added
- Acoustic routing policy: environmental EFX only on positional proximity voice; group and radio stay dry.
- OpenAL output-health state machine: `ALC_EXT_disconnect` / default-device change detection, UNAVAILABLE debounce, bound/default-device migration guard, voice-owned retry.
### Changed
- Playback channel and listening-state handling for the above (Forge client only; wire, Gateway, Paper, Addon API unchanged from RC6).

## [RC6] — 2026-09-17 — `AV-PREMIUM-COMPLETION-RC6-20260917-58` — `aaa7294d…`
### Added
- Environmental acoustics (OUTDOOR / ROOM / CAVE / UNDERWATER) with OpenAL EFX and hysteresis.
- Talking nametag suffix aligned with vanilla normal/sneak/sleep nameplates.
- Raw keyboard/mouse PTT path with immediate local indicator (120 ms residual window).
- Speaker/headset recovery through a controlled Minecraft sound reload.

## [RC5] — 2026-09-17 — `AV-LEGACY-AGENT-OBSERVABILITY-RC5-20260917-47` — `6fab0865…`
### Added
- Cumulative Legacy Agent media-drop telemetry across reconnects, exposed through `/avdebug`.
- Canary evidence engine, status parsers, guarded install/rollback tooling (v2.1 → v3.7).
Real-client runtime evidence recorded on this build (CLIENT59–62).

## [RC4] — 2026-09-16 — `AV-LEGACY-AGENT-RC4-20260916-46` — `8e5a6fe5…`
### Added
- Fail-closed Legacy Forge/Crucible Agent mode and operational/debug readiness.

## [RC1–RC3] — 2026-09-15/16 — `e38cfe33…`
Sealed packaging of the CLIENT44 baseline (logical NAT rebind lifecycle, ~95 % planning estimate). Gateway JAR corrected from `2218962a…` (RC1) to `e4329bed…` (RC2+).

## Checkpoints between 022dc1f and RC1 (2026-09-13 → 09-15)
### Added
- Explicit session UUIDs with session-bound AEAD; MTU ≤ 1200 (CLIENT19–22).
- Persistent Gateway moderation `/avvoice`; public Addon API v1; cross-server radio `/avradio` (CLIENT23–25).
- Quality presets and live bitrate; speaker panel; touch/hold-to-talk; per-source voice gain (CLIENT11–17).
- Aggregate protocol telemetry (CLIENT18–20); legacy invite TTL/bounds (CLIENT21).
### Fixed
- Capture restart rewound the media sequence (reproduced: expected 3, received 0) — MIC-RECOVERY-01.
- Retired outbound epoch tombstones eventually blocked new transient speakers in long sessions (CLIENT33).
- Per-IP HELLO burst 20 → 64 so 32 clients behind one NAT can bootstrap together (CLIENT39).
- Decoder streams capped at 256 (CLIENT28); retired default speaker-control entries reclaimed (CLIENT34).

## [0.1.0-alpha.5 … 0.1.0-alpha.1] — 2026-09-11 / 09-12 (tags preserved)
- alpha.5 `60fb120` portable capture backends · alpha.4 `7cdfa6d` native Opus · alpha.3 `378f622` secure transport · alpha.2 `812c24d` jitter + pooled playback · alpha.1 `77e9094` foundation.
- Gate 6 (`fa456ac` → `022dc1f`): SVC adapter, Velocity Gateway, per-backend PSKs, distance/whisper metadata, soak/backpressure/restart recovery, federated group authority.

## ProxyChat upstream (Julius Meinking, MIT) — 2026-05-08 / 05-09
Releases 0.1.0 – 0.3.1 preserved in history up to fork point `a4fa791`.
