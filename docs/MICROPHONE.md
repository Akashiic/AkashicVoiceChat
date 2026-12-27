# Microphone processing

What happens to a player's voice between the microphone and the Opus encoder. Code: `client/audio/enhance/`. The live capture (`MicCapture`) and the microphone test (`MicLevelMonitor`) use the same class, `MicEnhancer`.

```text
microphone → rumble filter → noise reduction → gain (automatic or fixed) → limiter → voice activation → Opus
```

## Settings

All in `client` of the configuration file. Changes in the menu apply at once.

| Key | Default | Meaning |
|---|---|---|
| `noiseReduction` | `true` | Removes fans, keyboards and hiss. Adds 20 ms of delay. |
| `automaticGain` | `true`, or `false` if the file already has a `microphoneAmplification` other than 1.0 | Brings every voice to about -20 dBFS, with -12 to +18 dB. |
| `microphoneAmplification` | `1.0` | As before while automatic gain is off. While it is on, it is the gain to begin with, and it still counts for voice activation. |
| `noiseSuppression` | `false` | Unchanged: only the old high-pass filter against rumble. |

With `noiseReduction=false` and `automaticGain=false` the samples and the voice activation level are the same as before this feature, bit by bit, and there is no added delay (tested by `MicEnhancerSmoke`).

## Decisions

- **RNNoise 0.2 in Java, no native library.** The network runs wherever the game runs. The port and the C library with the same network differ by 46 to 61 dB below the signal on six recordings. Network and license: `META-INF/licenses/rnnoise/`; `tools/rnnoise/export_weights.py` makes the file from a compiled library.
- **A clean microphone keeps its sound.** Even a good network takes something from a voice. With a noise floor below -68 dBFS, words pass unchanged except for a 60 Hz high-pass, and only the pauses are cleaned. Above -58 dBFS the reduction is complete. Between them it fades.
- **Automatic gain listens only to speech.** The network says when somebody speaks, so pauses and keyboards never turn the microphone up. The gain is held in silence and is limited where it would lift the noise.
- **Voice activation measures the voice before the automatic gain**, so the gain cannot open the microphone, and a threshold that worked keeps working.
- **Nothing recorded before a mute is sent.** The samples waiting inside are dropped when the permission to send changes. While nothing may be sent, the network rests.
- **Slow computers.** If cleaning 20 ms of voice takes more than 14 ms on average, both features rest until the microphone is opened again. The log says so once. Until the network is loaded (well under a second, on a thread of its own) the voice goes out as before.

## Microphone test

In **Settings**, the test plays the player's voice after all of the above and after the codec at the chosen quality. It says what is wrong, worst first: clipping, voice below the activation threshold, too quiet, noisy, or good. The buttons for noise reduction and automatic gain work during the test, to compare. A sound that stays loud for 1.5 seconds without a pause is taken for feedback from the speakers, and playing stops.

## Volume and mute of other players

`config/akashicvoicechat-players.txt` keeps the volume and mute that the player chose for others, one line per player UUID. It holds 4,096 choices at most and drops the oldest. On servers without account authentication a UUID stands for a name. Deleting the file resets everybody.

## Measurements

AUTOMATED, on recorded speech with synthetic noise, one core of a cloud machine, Java 21. Pause is the noise left between words.

| Sound | Pause before | Pause after |
|---|---:|---:|
| Fan, 15 dB below the voice | -37.9 dBFS | -111.9 dBFS |
| Fan, 5 dB below the voice | -27.9 dBFS | -83.5 dBFS |
| Hiss, -45 dBFS | -45 dBFS | -109.7 dBFS |
| Keyboard | -38 dBFS | -58.1 dBFS |

| Voice at the microphone | After automatic gain |
|---:|---:|
| -23 dBFS | -20.2 dBFS |
| -43 dBFS | -26.0 dBFS (limit of +18 dB) |
| -11 dBFS | -19.8 dBFS |

Cost: 0.7 to 0.9 ms for 10 ms of voice, about 8% of one core, only while the voice may be sent.

Not checked: real microphones, headsets, phones, and anybody's ears. Gate G3 stays open.
