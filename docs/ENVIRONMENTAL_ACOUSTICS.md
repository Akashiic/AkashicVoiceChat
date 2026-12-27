# Environmental acoustics

How the surroundings shape nearby voices. Group and radio voices are never touched.

## Why it was rebuilt

The first version called a place a cave when the sky was hidden and fewer than four of five short rays met an opaque block. A tree, a porch, a wooden house and a single block overhead all passed that test and got a 2.8 s tail.

It also left the reverb level to OpenAL's distance estimate. The voice faded with distance and the reverb barely did. Rendered through OpenAL Soft 1.25.2, the version of TEOF 7.9, the clarity (C50) of a voice in the cave preset fell from 16 dB at 4 blocks to 2 dB at 24 and -1 dB at 40, where the reverb is louder than the voice.

## How it works now

Client thread, a few rays per tick:

1. `RoomProbe` follows 64 sound paths from the listener through up to four reflections. It measures how many leave for the open air, the average distance between reflections, and how much the blocks absorb. `MinecraftVoxels` maps blocks to materials, including modded ones, and treats open doors as holes.
2. `VoiceReverb` turns that into reverb only if the space is closed, large and reverberant. Failing any one of the three leaves the voice dry.
3. `ReverbTracker` needs one second of steady evidence before the first sound of reverb, fades in slowly and fades out in 0.3 s.
4. `OcclusionProbe` compares five parallel paths to each speaker and follows the clearest. The loss is capped at 5 dB, plus 12 dB at high frequencies, so a voice behind a wall stays understandable.

`AcousticEngine` hands an immutable `AcousticScene` to the audio thread. `VoiceEnvironmentEffects` applies it: one reverb slot, and a direct filter and reverb send for each voice.

## The clarity limit

The reverb level comes from the lowest C50 the player accepts, not from a preset. The send follows the voice's own distance gain, so the limit holds at every distance.

| `acousticIntensity` | Lowest C50 | Dry below / full above (mean free path) |
|---|---|---|
| `subtle` | 12 dB | 5 / 11 blocks |
| `natural` (default) | 9 dB | 4 / 9 blocks |
| `cinematic` | 6 dB | 3.4 / 7.5 blocks |

Rendered check for `natural` with a 2.6 s tail: 11.1 dB at 4 blocks and 11.0 dB at 40, so the voice is a little clearer than the limit asks. The slot gain was measured on OpenAL Soft 1.25.2. Another OpenAL implementation may differ by a few dB.

## Settings

| Key (`client`) | Default | Meaning |
|---|---|---|
| `environmentalAcoustics` | `true` | Existing master switch, same meaning. `false` turns off everything on this page. |
| `acousticIntensity` | `natural` | `subtle`, `natural` or `cinematic`. Unknown text counts as `natural`. |
| `voiceOcclusion` | `true` | Soften voices that come through walls. |

The Ambience button in the voice settings cycles through off, subtle, natural and cinematic.

## Evidence

AUTOMATED: `tools/qa/AcousticsSmoke.java` (twelve everyday places that must stay dry while walking around in them, three large spaces that must ring, the clarity limit, fades, water, walls), `tools/qa/OpenAlEfxSmoke.java` on a real OpenAL context, and `tools/qa/OpenAlReverbClaritySmoke.java`, which records what OpenAL plays and checks its C50 at 4 and 40 blocks. Nothing here has been heard in game yet: gates G3 and G6 stay open.

## Known limits

- A listener outside does not hear the reverb of a speaker inside a cave.
- A closed space wider than 48 blocks in most directions counts as open.
