# Issues register

Mirror of the GitHub Issues of this repository as created on 2026-10-04 (milestone `stable-v1`). GitHub is the live system; this file records the initial set and the reasoning, so the register survives outside GitHub. **Pinned:** #1, #2, #3.

Legend - Evidence: LO = LIVE-OBSERVED, ST = STATIC, AU = AUTOMATED, none = no evidence yet.

| # | Title | Type | Sev. | Evidence | Source | Depends on / blocks |
|---:|---|---|---|---|---|---|
| 1 | Stable-v1 homologation tracker (pinned) | tracking | - | - | `PROJECT_STATE.md` | umbrella |
| 2 | Closed 2026-12-27 (fixed in PR 30). Version label is not a build identity (pinned) | provenance | medium | ST + LO | `VERSIONING_AND_PROVENANCE.md` | blocks attribution of all field evidence |
| 3 | Closed 2026-12-27 (moved to #1). OpenAL natives unlinked after sound-system reload (pinned) | defect | high | LO (desktop) | F1 | blocks #14; related #5, #17 |
| 4 | Closed 2026-12-27 (fixed in PR 30; behind Velocity to be checked). Voice-server timeouts around backend transfers (direct mode) | defect | medium | LO | F2 (H2) | related #9, #10 |
| 5 | Closed 2026-12-27 (moved to #1). Output-recovery events in ordinary sessions | defect | medium | LO | F3 | related #3, #14 |
| 6 | Closed 2026-12-27 (fixed in PR 27). Missing `modern_fonts.json` ERROR every launch | defect | low | LO | F4 | - |
| 7 | Closed 2026-12-27 (audited: at most 8 buffers per channel). Audio-thread OOM in `PlaybackChannel.recycleProcessed` | defect | low | LO (once) | F5 | related #3 |
| 8 | Closed 2026-12-27 (reviewed in PR 30). Re-verify carried-over items from CONTINUITY | verification | - | ST | `PROJECT_STATE.md` section 5 | overlaps #3 |
| 9 | Closed 2026-12-27 (moved to #1). G1 Controlled backend process restart | gate | - | none live | `HOMOLOGATION.md` | needs #2, #4 |
| 10 | Closed 2026-12-27 (moved to #1). G2 Two-client WAN listening | gate | - | none live | `HOMOLOGATION.md` | needs #2, #3, #4 |
| 11 | Closed 2026-12-27 (moved to #1). G3 Acoustic review + AGC/limiter (implemented, listening test open) | gate | - | none | `HOMOLOGATION.md` | needs #10 |
| 12 | Closed 2026-12-27 (moved to #1). G4 Real mobile acceptance (failing on tested runs) | gate | - | LO (negative) | F6, F7 | needs #17, #18 |
| 13 | Closed 2026-12-27 (moved to #1). G5 Controlled production canary | gate | - | none | `HOMOLOGATION.md` | needs G1-G4 triage |
| 14 | Closed 2026-12-27 (moved to #1). G6 Premium live acceptance | gate | - | none live | `HOMOLOGATION.md` | needs #3, #5 |
| 15 | Closed 2026-12-27 (superseded by CI, run 52136774009 on a099e57). Re-execute builds and QA from committed source | build | - | none | `BUILD_AND_QA.md` | related #2, #16 |
| 16 | Closed 2026-12-27 (workflow in place; decisions left are in #1). Build and promotion workflow | workflow | - | ST | `FRAGMENTATION_MAP.md` | related #2, #15 |
| 17 | Closed 2026-12-27 (moved to #1). RC7 output-health poll kills playback thread on LWJGL 3 | defect | high | LO (device, once) | F7 (H3) | blocks #12 |
| 18 | No audio capture backend opens a microphone on device | defect | high | LO (device, 10/10) | F6 | blocks #12 |

## Updates of 2026-12-27

An issue closes when its fix is merged and shown by a test. Those that need a phone or a real headset stay open.

- **#6** fixed: the mod ships an empty, valid `glyphs/modern_fonts.json`. The format was read from NecroTempus 2.2.0, which logs one INFO line for it (STATIC).
- **#7** the OpenAL buffers of a channel are bounded: a new one is made only when none can be reused, and at most eight are queued (STATIC). The audio thread also survives an `OutOfMemoryError` now, see #17.
- **#2** done: the hash of the exact source is in the jar, the start log, `/avdebug` and `/avstats`, and the CI refuses a changed tree (`BuildIdentitySmoke`, AUTOMATED; start log and `/avdebug` LIVE-OBSERVED on a development server). See `VERSIONING_AND_PROVENANCE.md` section 7.
- **#4** done, H2 confirmed: the client sees the join and reconnects at once. Two real voice servers and the real client: 22 ms (`ServerTransferSmoke`, AUTOMATED). A development client that received a second join on the same connection, as behind a proxy, had voice again in the same second (LIVE-OBSERVED). Behind Velocity with TEOF: to be checked.
- **#8** every item reviewed, see the table below.
- **#18** the cause needs a device. What the code could get wrong is fixed, and the log now names what each backend answered. See the section below.
- **#17** the audio thread goes on in a new thread, with a new native stack, when LWJGL 3 reports `Out of stack space` (`PlaybackCleanupSmoke`, AUTOMATED). H3 was not reproduced: 23.2 million health polls on LWJGL 3.4.3 with lwjgl3ify 3.1.2 leaked nothing (AUTOMATED, null device). Which call filled the stack on the phone is unknown.

### Items of #8

| Item | Result | Shown by |
|---|---|---|
| Message-size budget | A full group (64 members, longest names) takes 2,358 bytes, a roster of 800 players 27,202. Both stay below the Gateway's limit of 30,000 and the 32,767 of a custom payload | `GroupAuthoritySmoke`, `LegacyForgeGroupCodecTest` |
| Invitation limits and expiry | 64 per group, 8 per recipient, 4,096 in total, 5 minutes; the same in the Gateway | `LegacyGroupInviteBookSmoke`, `FederatedGroupDirectoryTest` |
| Persistent group authority | Name, owner and order of joining survive a restart. The owner who leaves hands over to the member who joined first | `GroupAuthoritySmoke`, `GroupIndexSmoke` |
| Permission and moderation parity | Only members invite, one group per player, 64 members, on both sides. The direct server had no voice mute: `/avvoice` is new | `SpatialDeliverySmoke`, `GroupAuthoritySmoke`, `GatewayModerationRuntimeTest` |
| Native OpenAL lifecycle | Covered by the programs of #3 and #17 on LWJGL 3 with a null device. A real headset is part of G6 | `OpenAlHotplugSmoke`, `OpenAlOutputHealthSmoke`, `PlaybackCleanupSmoke` |

The review found one defect: the group requests of players ran on network threads (see the changelog).

### What is left of #18

The ten sessions ran RC7, whose message did not say why each backend refused. Java inside an Android launcher has no working `javax.sound`, so the launcher's OpenAL is the only way to the microphone, and it needs Android's microphone permission. The authors of [another mod](https://www.curseforge.com/minecraft/mc-addons/smiley-openal) report that this way works in Zalith and PojavLauncher (reported by others, not verified here).

On a device: allow the microphone for the launcher, start the current jar and read the line `Microphone unavailable: ...`. If the permission is there and OpenAL still refuses, a capture backend of our own (AAudio) is the next step.

## Hypotheses carried by the issues (all unverified)

- **#3 on LWJGL 3** (2026-12-27): `OpenAlTeardownSmoke` calls OpenAL while the engine is closed and opened, without a failure (AUTOMATED). The defect belongs to LWJGL 2, where voice still waits for the tick. A real sound reload in the pack is to be checked.
- **H1** (#3): LWJGL 2.9.1 `AL.destroy()` resets AL/ALC/EFX native stubs, so calls between destroy and the next `AL.create()` raise `UnsatisfiedLinkError`.
- **H2** (#4): the client could rebootstrap on transfer instead of waiting for the timeout. Confirmed on 2026-12-27.
- **H3** (#17): each health poll leaks LWJGL 3 `MemoryStack` space until exhaustion.

## Suggested triage order

#2 -> #16 -> #15 (identity and reproducibility), then #3, #17, #18, #4, #5, #7, #6, then #8, then the gates in numeric order, with G6 (#14) only after #3 and #5.

## How to maintain

When an issue changes state on GitHub, update this table and cite the evidence file in the same commit as any change to `PROJECT_STATE.md` or `HOMOLOGATION.md`. Since 2026-12-27 the live tests are one checklist, #1, and issues #3, #5, #9 to #14 and #17 were closed into it. Closing them confirmed nothing: a gate stays OPEN in `HOMOLOGATION.md`, and its box in #1 stays unticked, until a dated folder under `docs/evidence/` holds the primitive observations.
