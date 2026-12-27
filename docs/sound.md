# The sound of GTACTV

Everything you hear goes through `audio/Audio.kt` (24 kHz stereo, one thread, blocks of 512 samples). The game writes its inputs every
frame and drops one-shot events in a queue; nothing in there touches OpenGL. Rebuilt on 27 December 2026.

## The water is not to be touched

The owner loves the water, the splashes against the boat above all, exactly as it is. **Same files, same volumes, same behaviour.**

- The files: `bow hlap lap plap bubbles slap0-4 hslap0-4 plip0-1 splash0-3` in `sfx.bank`. A test (`suoni: l'acqua è la stessa`) has the checksum of every sample.
- It has volumes of its own: `waterVol` (its slider) times `waterBow` / `waterLap` / `waterFx`. These three used to be the engine's, the ambience's and
  the effects' sliders: `Settings` froze them where they stood for each player the first time the game ran with a water slider, so nobody heard a change.
- Its one-shot sounds are marked (`Voice.water`): they never give way when there are too many voices.
- To check a change to the mixer: `tools/audio/bench` renders scenes 06 and 07 (water alone) on the desktop, before and after. The biggest difference must be 0.00003 (the last bit).

## The motors

`core/Motors.kt`, pure, tested. Nine kinds; `Motors.of(hp, inboard)` for your own boat, `Motors.ofBoat(...)` for any boat of `boats/catalog.txt`.

| Kind | Who has it | Recorded from |
|---|---|---|
| Small outboard | up to 30 hp | Tohatsu 3.5 |
| Medium outboard | 31-170 hp | a 4-stroke from idle to full, a Yamaha slowing down |
| Big outboard | over 170 hp | Mercury Verado 300, two Suzuki 250, others |
| Inboard diesel | your Yanmar / Vetus / Volvo, small work boats | Volvo Penta MD22, Mercedes 180D marine, Yanmar at three speeds |
| Taxi, ambulance | the taxi, private motoscafi; the idroambulanza | Cummins 5.9, Arvor 215 (diesel), a big fishing boat |
| Police launch | the launch, the patrols (two engines) | the fishing boat, Cummins, Arvor |
| Mototopo / barge | the transport job, the city's work boats | a narrowboat's two-stroke, a barge, a steam-like chug |
| Vaporetto | the ACTV | the fishing boat, and the gears' song of a real Venetian vaporetto |

How it works: every recording has each cycle of the engine marked (`tools/audio/engines.py`). A voice reads pieces a third to a second long, taken where the engine was
turning at the revs wanted now, all in step with one shaft, so overlapping pieces add up. Between two recordings both play. No loops, no steps (test: under 3.5 dB anywhere,
in fact under 1.6). On top: recorded starts and stops, the starter motor, the clunk of the lever, astern (duller, more bubbles), the propeller out of the water
(revs and tone fly up), load, misfires for the last drops of fuel / weed / wear / damage, a remapped or open-exhaust engine (sharper, pops when you shut it), two engines
a little apart. On a long run at the same speed it steps back 1.5 dB and gets duller, and comes back at the first touch of the lever.

Inputs for it: `motor motorTwin motorTop starving worn tuned hushed` and the old `engineOn throttle speed trim airborne propLoad tangle revBlip`; all fed by `render/Ears.kt`.
The recordings (`assets/audio/motor_*.pack`) are read when that motor is first near, off the audio thread, and let go after two minutes unheard.

## Where you are

`render/Ears.kt` measures the water to the wall on either side and whether a bridge or a covered passage is over you. Motors, horns and sirens come back from the walls after
the real delay, and ring under a vault. `cabin` muffles your motor and what is outside when you are at the wheel of a boat with a cabin. The seven nearest boats have a motor each, with distance, air, Doppler, and duller behind you.

## Every sound, what starts it, where it comes from

Rec: recorded. Weak: what I would replace first.

| Sound | Started by | Source | State |
|---|---|---|---|
| Your motor | the state of the boat, every block | rec (core/Motors) | new |
| Hub bubbles | low speed, throttle | rec | as it was |
| Bow water, rush, hull laps, quay laps, slaps, splashes, wakes | speed, waves, `EV_SPLASH EV_SLAP EV_WAKE` | rec (the rush is filtered noise) | untouched |
| ACTV boats, their wash and churn | `LiveBoats` | rec; the churn when docking is filtered noise | motors new; churn weak |
| Private boats, police patrols, suspects, other players | `Ears.boats`, `PoliceRun.sounds`, `RaidRun.sounds` | rec | **they were silent** but for suspects |
| Vaporetto horn / small boat's horn | bends, you in the way / your dash, boats you block | rec | new |
| Police siren, far siren, ambulance | chases, `EV_SIREN`, `AmbulanceRun.sirenOn` | rec | far one and ambulance new (a Dutch two-tone brought to the Italian notes) |
| Helicopter | `movers` | rec, three layers | as it was |
| Guns, hits, casings, ricochets, engine blowing up | `EV_GUN` | rec | as it was |
| Crash, explosion, glass | `EV_CRASH EV_EXPLODE EV_GLASS` | rec | new. The crack of fibreglass is planks and metal: weak |
| Knocks by material, scrape | `EV_IMPACT EV_SCRAPE` | rec + a low thud | scrape is one short recording: weak |
| Ignition key, switches | `EV_KEY` | rec | new |
| Starter motor | `EV_CRANK` | rec, by kind of motor | new; the outboard's is a car's |
| Pump, nozzle, low fuel, coughs | `EV_PUMP EV_FUEL_ALARM EV_COUGH` | rec | new |
| Trim rams, crane | `EV_RAMS`, `EV_PUMP` kind 1 | rec (hydraulic lift) | new |
| Ropes, docking, leaving | `EV_ROPE EV_DOCK EV_DEPART` | rec (ropes recorded in Venice) | ropes new |
| Cabin door, steps on deck and quay | `EV_DOOR EV_STEP` | rec | new, were missing |
| Oar, reel, bail, cork grip, ice | the gondola ferry, fishing | rec | new. The bail is a button: weak |
| Handcuffs, speed gun, radio | the police jobs | rec | new; the radio is real radio talk played backwards |
| Police stations: steps, doors, keys, chair, coffee, phone, bell, paper, lockers, bars, cat, rooms | `StationVisit` | rec, but `air_corte`, `tick` | new |
| People's voices | `PoliceVoice` | made with Qwen3-TTS | the owner decides about voices himself |
| Crowd, cafés, sellers, steps, pigeons | `TownSound` | rec | as it was |
| Hour, noon bells, gulls, terns | the clock, the birds you see | rec | as it was |
| Swallows and swifts | `EV_SWALLOW` | rec | new |
| Rain, drops, wind, thunder | the real weather | rec | as it was; one rain only: weak |
| Party's loudspeaker | `EV_PARTY` | our own tune, synthesised | weak, and it is music: left as an object of the city |
| Races | `EV_RACE` 0-5 | rec | new, for the races to use |
| Menu clicks | `EV_UI`, five styles | rec | new |
| Still missing | | | anchor chain, bilge pump, wind in the canopy, a boat dragged on stone, rain on a cabin roof |

## Volumes

Generale, Motori, Voci e radio, Effetti, Ambiente, Acqua, Musica; then Sirene, Altre barche, and the menu's. While somebody speaks the motors go down about 6 dB, the water and the
rest 3 (as before). A slow limiter holds the whole under 0.8, then the old soft knee. At most 40 one-shot sounds: the faintest fades out for a louder one; the same file never starts more than twice at once.

## Music

There is none. `audio/Music.kt` is a channel with nothing in it: its own `AudioTrack` at 48 kHz, its own thread, its own slider (`Settings.volMusic`), down to 22 % in 0.2 s while
somebody speaks and back in 0.9 s, silent in pause. No thread runs until something is connected.

```kotlin
Music.connect(object : Music.Source {
    override fun read(out: ShortArray, frames: Int): Int { /* left, right, ... 16 bit, 48 kHz; may block; 0 = nothing yet, -1 = over */ }
    override fun close() { /* free it */ }
})
Music.connect(null)      // fades out and closes everything
```

To connect **Vibes** there are two ways:

1. **Vibes gives the sound to the game** (best: slider, ducking and pause all work). A bound service in Vibes writes 48 kHz PCM to a `ParcelFileDescriptor` pipe; here a `Source` reads the pipe. Protect
   the service with a `signature` permission (both apps signed with the same key) or check the caller's package.
2. **Vibes plays by itself in the background** (less work). The game asks for no audio focus, so nothing stops it. Drive it with a `MediaController` on Vibes' `MediaSession`: play, pause,
   next, and `setVolumeTo` for the slider. For the ducking, watch `Music.voices` and send Vibes a custom command, since `setVolumeTo` moves the phone's own volume.

## Making the files again

```
python3 tools/audio/engines.py <recordings> eng ; python3 tools/audio/effects.py <recordings> fx     # <freesound id>.flac, listed in CREDITS.md
python3 tools/audio/pack.py app/src/main/assets/audio/motor_big.pack eng/e_big*.wav                  # and so on for each family; fx/*.wav -> effetti.pack
```
`build_bank.py`, `build_police.py` and `town_bank.py` write plain `SFX1` banks: pass them through `pack.py` too (the game reads both). Packing loses nothing: it is lossless, 55-70 % of the size.

`tools/audio/bench`: the real mixer on the desktop, with stand-ins for Android's classes: `Run.kt` plays 29 scenes into WAV files and says what each costs, `cmp.py` compares two runs, `clicks.py` looks for pops.
