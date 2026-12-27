# 3D voice

How a proximity voice gets its direction and its loudness. Reverb, walls and water are a separate subject (`client/acoustics`).

**Evidence:** AUTOMATED (unit scenarios, a real server on loopback, and renders by OpenAL Soft 1.25.2, the library of TEOF 7.9). **In game: to be checked** (gate G3).

## Path of a position

1. The server reads each player every tick and sends the height of the mouth (`PlayerStateRegistry.mouthY`), not of the feet. Who hears whom is still decided from feet to feet with `voiceRadius`, as before.
2. A client that offers capabilities receives proximity voices as `SOUND_FRAME_V2`, which states the delivery radius. Any other client keeps receiving `SOUND_FRAME`. Older clients already read both.
3. Once per rendered frame, `SpatialSceneSampler` publishes an immutable `SpatialScene`: the local head and every loaded player, interpolated exactly like the picture.
4. The audio thread updates each `VoicePlacement` about every 8 ms, also between voice frames. It uses the loaded player when there is one within 16 blocks of the network position, and the smoothed network position otherwise. A jump of more than 8 blocks is applied at once.
5. The source is **relative to the listener**. `AL_POSITION` is the offset in the listener's frame and `AL_GAIN` carries volume × distance gain, with rolloff 0.

## Rules to keep

- Never write the OpenAL listener. It belongs to Minecraft's sound engine, which updates it every frame. Both writing to it made each one overwrite the other.
- Never set the distance model. It is global to the context.
- Distance affects a voice only through `AudioPlayback.Channel#setDistanceGain`.
- The up vector follows the pitch. With a fixed up vector, looking straight up or down loses left and right.
- Subtract world positions in double precision and only then convert to float.
- Other features read where a voice is from `AudioPlayback.spatialSpeakers()` (world coordinates, any thread).

## Loudness

Within `referenceDistance` a voice plays at full volume. Beyond it, `client.distanceCurve` chooses the slope:

| Value | Slope | Use |
|---|---|---|
| `natural` (default) | 6 dB per doubling | The curve the mod always had |
| `clear` | 4 dB per doubling | Distant speech stays louder, as measured in reverberant rooms |

When the server states its radius, the last 20 % fades to silence. When it does not (an older server), the curve has no fade, because the client's own `voiceRadius` may be shorter than the server's.

Within one block the source is raised towards the top of the head, so a voice that walks through the listener crosses smoothly instead of jumping from one ear to the other.

## Measurements

A 440 Hz tone through the production `AudioPlayback`, recorded with `ALSOFT_DRIVERS=wave`, base `49f21a2` against this version (`tools/qa/SpatialRenderProbe.java`):

| Case | Before | Now |
|---|---|---|
| Speaker at the side, listener looks straight down or up | same level in both ears | fully on the correct side |
| Ahead at 4 / 8 / 16 / 32 blocks | −16.2 / −22.3 / −28.3 / −34.3 dB | the same |
| At 47.5 of 48 blocks | −37.7 dB, then a cut | −81 dB |
| Largest step in 10 ms, speaker walks through the listener | 92 % | 5 % |
| Largest step in 10 ms, listener turns 360° per second | 14.6 % | 4.6 % |

## Limits

- Without HRTF, OpenAL pans between two ears: front and back sound alike and height is weak. HRTF (`ALC_SOFT_HRTF`) is a setting of the whole device, so it would change every sound of the game and belongs to the sound engine, not to this mod.
- `tools/qa/fixtures/spatial-contract` and `gain-contract` describe the previous contract (world positions, `setMaxDistance`). No runner in the repository executes them and they already failed on the base. `SpatialPlacementSmoke` and `SpatialDeliverySmoke` cover the current one.

## Sources

- [OpenAL 1.1 specification](https://www.openal.org/documentation/openal-1.1-specification.pdf) and the source of [OpenAL Soft](https://github.com/kcat/openal-soft) (relative sources, rolloff, panning).
- Kolarik and others, [Auditory distance perception in humans](https://www.ncbi.nlm.nih.gov/pmc/articles/PMC4744263/) (level by distance, outdoors and in rooms).
