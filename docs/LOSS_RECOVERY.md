# Loss recovery

Voice travels over UDP, so packets get lost. A lost packet used to be a gap of 20 ms that the decoder had to guess. Now a later packet brings the frame again, early enough to be played in its place. Evidence: AUTOMATED. In game: to be checked.

## Why not Opus FEC, and why not always

- The native Opus library of the mod (`opus-jni-rust` 1.0.4) does not expose FEC. Repeating the original frame needs nothing from the codec, and it returns the full quality, which FEC does not.
- Repeating every frame would double the traffic of every player, also on good connections, and would make a congested one worse. So frames are repeated only on a link that loses packets, only in the direction that loses them, and only while it does.

## How it works

1. Client and server (or Gateway) agree on it with `VoiceCapabilities.FRAME_RECOVERY` (bit 2). Without the agreement nothing changes on the wire, so old and new versions work together.
2. Each side counts the packets that never arrived. The packet counter of the AES-GCM envelope already shows them; nothing is added to measure it.
3. A receiver that measures loss sends `REPEAT_REQUEST` about once per second. A request lasts four seconds. When the loss ends, or the requests stop, plain packets return.
4. The sender puts one or two earlier frames of the same talker in front of the ordinary packet.
5. The receiver uses a repeated frame only where one is missing. The server or Gateway passes on a recovered microphone frame as an ordinary one, in order and only once, so listeners with an old version benefit too.

| Smoothed loss | Frames repeated per packet |
|---|---|
| from 1 % (until it falls below 0.3 %) | 1 |
| from 6 % (until it falls below 4 %) | 2 |

## Wire format

Both types exist only inside the encrypted envelope.

| Type | Content |
|---|---|
| `REPEATED_FRAMES` = `0x0D` | count (1 byte); for each frame, oldest first: distance (1 byte), length (2 bytes), Opus data; then the ordinary packet from its type byte on (`MIC_FRAME`, `SOUND_FRAME`, `V2` or `V3`) |
| `REPEAT_REQUEST` = `0x0E` | frames wanted, 1 or 2 (1 byte) |

## What it does not change

- **Encryption.** Same keys, counters, replay window and datagram limit. A repeated frame is encrypted again as part of a new packet; an old packet is never sent twice.
- **Privacy.** The server repeats to a listener only frames it already sent to that listener. Somebody who walks into range or joins a group does not hear what was said before. The client forgets its frames when the microphone is muted or released.
- **Limits.** A recovered microphone frame counts against the rate limit like a packet of its own. Extra traffic is capped at 64 KB/s for each receiver.
- **Delay.** Playback keeps its 60 to 100 ms of prebuffer. Nothing was added.

## Measurements

`LossRecoverySmoke`: ten minutes of one voice for each row on a virtual clock, with the production repeater, loss monitor, jitter buffer and playout clock. The network is synthetic.

| Loss | Mean burst | Jitter | Frames missing before | After |
|---|---|---|---|---|
| 0 % | none | 15 ms | 0 % | 0 %, no extra traffic |
| 2 % | 1 packet | 15 ms | 1.92 % | 0.03 % |
| 5 % | 1 packet | 30 ms | 4.93 % | 0.01 % |
| 10 % | 1 packet | 15 ms | 9.97 % | 0.10 % |
| 20 % | 1 packet | 30 ms | 19.96 % | 0.80 % |
| 5 % | 2 packets | 15 ms | 4.86 % | 1.17 % |
| 10 % | 2 packets | 30 ms | 10.04 % | 2.53 % |

One repeated frame adds about 80 % to the voice data of that link, two add about 155 % (before encryption and UDP headers, which do not grow).

## Limits

- The first second or two of a new loss is not covered, because it has to be measured first.
- Three or more packets lost in a row leave a gap.
- The last frame before a pause has no later packet to bring it back.
- Loss between the Gateway and a backend does not exist: that link is TCP.

## Settings and counters

- `voice.lossRecovery` (default `true`) in the config of the client and of the direct server. `false` on either side turns it off for that connection. The Gateway has no switch.
- `/avstats` shows how many frames were recovered, the loss measured on the connection, and how many frames are repeated in each direction.
