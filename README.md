# White Hour

When the bell sounds, there are two minutes to get home. Mist rolls over the low roads,
footsteps follow you around corners and a figure might cross the trail. The hilltops stay clear.

White Hour is a Fabric mod for **Minecraft 26.4.x**. Starting with alpha.5 the same JAR
supports 26.4 and 26.4.1. Use the same game and mod versions on the client and server,
Java 25, Fabric Loader 0.20.1 or later and a matching [Fabric API](https://modrinth.com/mod/fabric-api)
build (0.169.3 or later). The alpha supports single-player
and dedicated worlds. Back up your world before installing or upgrading.

## Living with the mist

In Creative, open the **White Hour** tab for all three instruments, their drawings,
tablets and carvings, the **Field Journal**, four lantern supports and a bell.
The instruments also remain in their usual vanilla tabs. Their tooltips follow your key bindings.
Craft the Field Journal with a book, white dye and string.

* The cycle runs for 80 minutes of active play. Clear weather lasts 64 minutes, followed
  by a two-minute warning, 12 minutes of dense mist and two minutes of clearing.
  Empty servers pause the cycle. Sleeping and daylight commands leave it alone.
* Listen for three spaced strikes from the nearest village bell. Each player hears
  one bell per strike, even when several are in range. The light turns cool,
  the first bank travels inland from low ground and the wind falls quiet just before the wave.
  One long strike marks the start of clearing. A short, broken chime can be an illusion.
  In the last 15 seconds of a normal warning, you may hear a horse snort, a wolf
  whine or a cat call. Cows and parrots can also react. Chickens briefly quiet down.
  Only one nearby animal sounds the warning for a group of listeners. Idle animals
  can glance upwind using their normal look controls. Riders keep control of their mounts.
  After the wave passes, thin pools of mist and dew fade over two minutes.
* The server picks a pattern and wind direction for each wave and saves both with the world.
  Normal waves (45%) alternate with low mist along the ground (20%), fast gusts and gaps
  (15%), still air with fewer encounters (10%) and deep banks with more encounters (10%).
* Look down from **Y 96** to see the fog bank from safety. A tower works just as well as a hill.
  The fog is thickest at Y 72 and below. Only the Overworld is affected by default.
* A closed house or a deep cellar protects its occupants. Outdoor air can reach up to
  12 blocks into a passage. Open the door briefly and the room stays protected for five seconds.
  Mist starts drifting in during this grace period. Leave the door open and the draft
  spreads across the floor and rises. A breach in a wall or window immediately lets mist in.
  Sealing the room restores protection while the last visible wisps disperse.
  Watch the edges of cold windows for condensation. Specks of dust catch the light
  and a working furnace occasionally gives off steam. The Minimal particle setting
  disables both dust and steam. Wading with your eyes above water still leaves you exposed.
* Use a **Mist Gauge** to check a building site. Its red ring rises with the mist.
  Use it in the air with either hand to check shelter and ward coverage where
  you stand, even in clear weather. The ring glints in a sealed room. A short
  thread of particles marks a visible opening. The reading distinguishes gaps
  from open doors and trapdoors and shows how many seconds of protection remain.
  A placed post has seven readings, from 0 under cover to 6 in the densest mist.
  Watch for condensation on the post and on the instruments in your hands.
* The **White Hour Clock** ticks in your hand and clicks just before a phase change.
  Its needle sweeps through four sectors, from cream (clear) through gold (warning)
  and dark blue (dense mist) to light blue (clearing). The dial also works in your
  hotbar and in item frames. Use the clock to lift it. Enable **Clock in hand**
  in the Hints tab to see the exact time remaining.
* Press Use once for a brief reading beside your hand or the block you inspect
  when its hint is enabled.
  In third person or when space is tight, the reading moves to the corner. Holding
  Use still places blocks normally. Check the inventory tooltips for controls.
  Phase changes leave the action bar free. By default only approaching mist
  triggers a message. An open clock reading includes the warning.
* Stand a **Ward Lantern** on stone bricks, deepslate bricks, chiseled stone bricks or
  chiseled deepslate. It can also hang directly under either chiseled block.
  A lantern on a chain is decorative. Data packs can change the support lists
  with `#whitehour:lantern_bases` and `#whitehour:lantern_mounts`. The tooltip shows
  examples from the current world.
  Charging takes one minute of clear weather. Check the lantern's range, charging
  time or support in Jade, or enable **Inspect a lantern** in the Hints tab.
  A ready lantern protects a 12-block radius. Opaque walls block the field.
  Moving the lantern or removing its support resets it. There is no fuel cost.
  The mist curls gently around the field. As you step inside, the wind dies away
  and you may hear the wick crackle.
* Hold a **Mist Gauge** in either hand to trace the outer boundary of nearby active
  wards on the ground, even in clear weather. The line follows the protected area
  for a standing player. Put the gauge away to hide it.
* Other players can see a carried **Ward Lantern** through the mist. Sneak and use
  it in the air to raise it for three seconds. Two warm pulses shine ahead of you.
  Raised lanterns have priority when many lights compete for space. The glow needs line of sight
  and fades within 30 blocks or the server's visibility limit, whichever is closer.
  With [LambDynamicLights](https://modrinth.com/mod/lambdynamiclights), carrying a lantern
  in either hand also lights the path at level 9. Only a placed, ready lantern holds back the mist.
* In first person, your hand grips the lantern handle, the gauge shaft or the edge of
  the clock. The arms use your skin and sleeve settings. All three instruments have
  three-dimensional models in either hand and in third person. The lantern swings
  with your stride and its flame reacts when you cross a ward.
* With [Jade](https://modrinth.com/mod/jade) on both sides, look at a lantern or gauge
  within reach to read the same information as a manual inspection. The server checks
  your line of sight. Reading the tooltip does not activate the instrument.
  While Jade shows the reading, inspecting that block skips the duplicate text.
  Other readings move out of the tooltip's way when space allows.
  Inspecting a charged lantern still reveals the edge of its field.
* On exposed ground, disorientation builds over about four minutes. Take shelter to
  recover. Both buildup and recovery pause while you wait to respawn.
  On a first login during a dense wave you have 30 seconds before further buildup.
  A reconnect cannot renew the grace period. No damage, movement changes or teleportation.
* During dense mist, exposed players lose their overhead name even at close range.
  Jade shows a generic player label. The vanilla locator bar and Xaero's entity radar
  also lose track of them. Friends in a shelter, inside an active ward or on high
  ground stay visible. Chat, the player list, saved waypoints and independent party
  trackers are unaffected.
* With Xaero's Minimap or World Map installed, exposed players lose sight of the map,
  compass and waypoint overlays during the dense phase. Shelter, ward light or sufficient
  height restores access. Map files and individual preferences are left untouched.

The renderer integrates animated density up to the visible surface. Rays follow the
camera's optical origin during view bobbing. In dense outdoor mist, nearby samples
follow fixed planes in the world. The ray crosses a changing mix of straight and
diagonal planes as you turn. Looking up or down shifts the weight onto horizontal
planes at fixed heights. Approaching a wall shortens the last interval without
shifting earlier samples. Above the bank and inside shelters, the renderer
gradually returns to wider intervals. As the spacing increases, fine
strands fade first, followed by curls and finally the low layer over terrain and water.
In the lower half of the bank, neighbouring pixels can share fog samples from the
same frame. At the edge of a branch or wall, the renderer keeps samples on the
visible side of the edge. It traces a fresh ray if none match or their opacity
varies too much. Once a room fills with mist, doorway wisps can share samples too.
The crest, partially filled rooms, light halos, the gauge line and footsteps retain
full resolution. The extra RGBA16F texture uses about 4 MiB at 1080p or 16 MiB at 4K.

Two grids store the shape of the fog in world space. The near grid samples every
half block and carries small billows along the local wind. The other samples every
two blocks. Between ticks the renderer aligns the grids by world position and
blends matching cells. New cells, abrupt camera jumps and changes in terrain
or wind discard the old sample. Surfaces, lights and ward boundaries are drawn
from the current view. The two snapshots and the interpolated result together
use up to 9.4 MiB of GPU memory at any resolution.

A low layer gathers beside walls, in hollows and over water beneath short bridges.
The broad banks stay in place while smaller folds drift through them. During windy
waves the banks also move and the billows stretch into sheets. Wind bends around
walls, slows in their lee and accelerates between close banks. Wisps follow the
orientation of an opening and sink towards the floor. Mist colors shift with the
biome, sunlight, rain and lightning. Bright mist rolls off gently over snow, land
and water so the shapes of the billows remain visible in daylight. Broad folds
lower the visible top of the bank by up to 4.5 blocks under the default ceiling.
The server still uses the configured height for exposure and protection.
The vanilla Hide Lightning Flashes setting applies. Nearby torches, candles, lanterns,
campfires and lit windows scatter light through the mist, as do Ward Lanterns in other
players' hands. Light passing through a stained window picks up the glass color and
spreads outward along the wall normal.

White Hour needs no shader pack. With [Iris](https://modrinth.com/mod/iris), hand poses
and mist lighting adapt when you enable or disable a pack in game. White Hour leaves
your shader settings alone. Depth, reflections and light scattering can vary by pack.

Nearby stained glass blocks and panes show tinted mist behind the window. When
the depth buffer ends at the glass, a local block map estimates where that mist
ends. Small shapes and moving entities can differ from their exact outlines.

The renderer approximates roofs with a height map and traces shadows for
up to eight ward volumes. It selects 18 nearby lights and can use six more slots
while fading between them. A post hiding a nearby lantern no longer removes the
whole field. The gauge still follows the server’s list of visible wards. Small openings
and narrow obstructions may look different from the server's exact protection check.

During a whiteout, White Hour can use faster Vulkan shaders on Windows and Linux
x86_64. The client checks the GPU and prepares the shaders when you join a world.
Mesa drivers need a stable release of 25.3.0 or newer for this path. If a check
fails or an Iris shader pack is active, White Hour uses its standard shaders.
Both paths use the same visibility, lighting quality and render distance.

As the mist thickens, distant animals, footsteps and outdoor sounds lose volume
and high frequencies. Nearby steps stay clear. Village bells, voice, music and menus
keep their normal sound. AmbientSounds birds fall silent before the wave, and distant
Presence Footsteps fade with the mist. When Sound Physics Remastered is installed,
White Hour uses its filter. All three integrations are optional.

Inside a shelter, sounds with a clear path across the room stay distinct. Glass
softens outdoor sounds and solid walls muffle them further. Wind comes from an open
doorway and fades as it closes. Turn off **Room acoustics** in the client settings
to keep the original distance effects, ambience and illusions without this filtering
or the directional draft.

After you stop walking, you might hear your last three or four footsteps behind you,
including the change from wood to gravel. A gate you opened and the chest you checked
may sound again elsewhere in the mist, with the same pauses. Sometimes the sequence
belongs to a friend you saw within 12 blocks. A gate swinging open, footsteps,
arrows, tools, hoofbeats and oars can all leave a memory. The client matches ordinary
game sound events to visible actions and skips ambiguous or hidden players.
It keeps up to eight personal and eight observed sequences for at most five minutes
in RAM. Each lasts at most eight seconds. Only the sounds, timing and relative positions
remain in a completed sequence. No microphone audio, voice chat or chat messages
are collected. This history is never saved or sent. Two memories of friends
must be at least two minutes apart.

Sometimes an invisible passerby crosses a clear stretch of ground
ahead, stirring a curl of mist at each step. The sounds, figures and curls are private
to the player who experiences them. They create no entities or blocks and require
neither microphone access nor Origins.

The server considers nearby terrain when an encounter is due. Listen for a creak
at a gate, a rustle in leaves, a splash by the river or loose stones on a rocky floor.
A figure can wait by a sign, watch from a tree, walk alongside you or disappear
down the road. Sometimes there are two. Another may appear when you look back.

A pale green light occasionally drifts across the road, skims the water or gathers at
a dark window. It fades in and out once over 3.7 seconds. It gives no protection
and never flashes the lantern signal. Each player gets a single 20% chance at their
first scheduled visual encounter of the wave, starting at 60% disorientation.
It replaces that encounter. Unsuitable terrain can still keep it from appearing.
Reconnecting or restarting the world preserves the result, including a miss.

## Learning the recipes

Use a drawing or tablet in the air, or use a carving where you find it. Learning
a new recipe from a drawing uses up one copy, even in Creative. Tablets and carvings
can be read by any number of players. A green tooltip marks recipes you already know,
even in a chest. Trying to learn one again shows a reminder and keeps the drawing.
Once you know a carving, use it again with paper in your main hand to make a drawing
for a friend. Making a copy costs one sheet if it fits in your inventory.

| Recipe | Carvings | Drawings | Tablets |
| --- | --- | --- | --- |
| Ward Lantern | Village lantern workshops, guard posts, deep cave niches | Village weaponsmith and toolsmith house chests, mineshaft chest minecarts | Trail ruins |
| Mist Gauge | Stone marks in the lowlands | Abandoned camps, fishing huts, igloo basements | Desert wells |
| White Hour Clock | Mosaics on high ground | Shipwreck map chests, village cartographer house chests, pillager outposts | Warm and cold ocean ruins |

Collect a lantern, white dye or a clock to see a search hint in the Adventure
advancements. You can use a gifted instrument immediately. Crafting it in your
inventory or at a crafting table requires the recipe in your own book. Recipes already
in the book stay unlocked. Once anyone learns a recipe, vanilla crafters can make
that instrument in every dimension of the same world.

Server owners can enable `cartographerDrawings` in `server.json` (off by default).
Master cartographers then offer each drawing for a book and a base price of eight
emeralds. After `/whitehour reload`, reopen the trade screen to see the change.

## Configuration

Files are created under `config/whitehour/`. Existing files retain administrator and player
settings. Missing keys take their defaults. If the client cannot parse `client.json`,
it moves the damaged file to `client.json.bad` (numbered if needed), restores defaults
and shows the backup path. Access errors leave the original in place. Server settings
still require a valid file.

Reloading the dimension list updates loaded lanterns. A supported lantern keeps its
charge deadline while its dimension is disabled. New phase lengths apply at the next
start of each phase. Extending a phase with `/whitehour time` slows the clock needle
for the rest of that sector. Warnings and retreats continue from their current strength.
Use full dimension IDs such as `minecraft:overworld`. An empty list disables the mist everywhere.

| File | Options |
| --- | --- |
| `server.json` | Phase durations, dimensions, density heights, `visibilityBlocks`, `intervalSeconds`, `silhouettes`, recovery rates, preparation time, lantern radius, door grace, penetration depth, `cartographerDrawings`, `obscureXaeroMaps` and `obscurePlayerNames` |
| `client.json` | Lighting `quality` (0 low, 1 balanced, 2 high), terrain `fogOcclusion`, `hints` (see below), mist `sounds`, `volume` (0 to 1), `clockTicking` and `roomAcoustics` (both on by default) |

In **Mods → White Hour → Hints**, choose which messages to see. Each switch
corresponds to a boolean inside the `hints` object in `client.json`.

| Group | Keys | Default |
| --- | --- | --- |
| Mist cycle | `warning` (approaching mist), `whiteout` (start), `retreat`, `clear` | Only `warning` on |
| In hand | `clock`, `gauge` | Only `gauge` on |
| Inspect a block | `lantern`, `post` | Only `post` on |
| Jade readings on hover | `jadeLantern`, `jadePost` | Both on when Jade is installed |
| Other | `map` (blocked map) | On |

With the defaults, turn off `warning` and turn on `whiteout` to keep the early
bell and see a message only when dense mist begins. Older files with `allPhaseMessages` enabled
keep all four announcements unless individually overridden. Jade and manual
inspection are independent. When both are on, matching readings appear only once.
Hiding a hint also skips its narration. Inventory tips always remain available.
Bells, instrument movement, ward boundaries and access to the map are unchanged.
Turn off `clockTicking` to mute regular ticks while keeping the warning click
when sounds are enabled.

`visibilityBlocks` (12–96, default 50) sets the reference distance for dense mist.
During a full whiteout, low outdoor sightlines fade to complete opacity from
39 to 60 blocks at the default setting. The end distance at full strength is
1.2 times the reference distance, with a minimum of 24 blocks. Ward Lanterns
extend nearby sightlines. Looking up toward the crest can reveal a summit
above a hidden valley. The limit eases away as the bank recedes or you climb.
All lighting presets share this visibility. Use `/whitehour reload` to change it
for everyone in a running world.

White Hour can skip drawing entire 16×16×16 terrain sections behind opaque mist.
It leaves chunks loaded and keeps the background around nearby water and glass.
The optimization follows **Use Fog Occlusion** in Sodium 0.9.x. Without Sodium,
use **Skip terrain hidden by mist** in White Hour's settings or set
`fogOcclusion` in `client.json` (default `true`). Other Sodium versions and active
Iris shader packs keep the full terrain list. Turning the optimization off
leaves visibility, render distance and simulation distance unchanged.

The server chooses each player's illusions. `intervalSeconds` (5–600, default 45) sets the
typical delay. Brief shelter stops queued footsteps and preserves the repeat limits of
the current wave. Set `silhouettes` to `false` to disable figures, the wandering light and
the invisible passerby. Muting mist sounds silences the ambience, ward edges and
auditory illusions. Setting `sounds` to `false` or `volume` to zero also restores normal
world audio and clears action history. Real bell signals use Minecraft's Blocks volume.
Visual cues remain visible.
The same rules apply in single-player through the integrated server.

**Upgrading**

Update the server and all clients together. Alpha.21 sends each player their ward
protection and clock progress, and adds a packet for the lantern boundary.
Existing saves keep their phase and time remaining. Alpha.19 adds a packet
for instrument readings. Fabric checks versions before joining and may label an
older installation as missing. Alpha.13
adds a packet for the handheld gauge. Existing standing lanterns retain their charge
on the same support. Alpha.8 syncs
phase timing for the clock using a new packet. Existing gauge posts start measuring
on their first random tick. Place them again if random ticks are disabled. Old
`intervalSeconds` and `silhouettes` entries in `client.json` are ignored. To change
the defaults, put these keys in `server.json`.

Set `obscurePlayerNames` to `false` on the server to restore player names,
Jade labels and normal locator and radar tracking. The separate `obscureXaeroMaps`
switch controls access to the exposed player's own map.
The two height settings initialize new saves. Existing worlds retain their boundary across reloads
and updates. Optional Mod Menu and YetAnotherConfigLib (YACL) expose the client settings in Mods → White Hour.
Saving there applies the values immediately. Restart after manual edits. Block tags in `data/whitehour/tags/block`
allow datapacks to adjust door, wall and base rules.

## Diagnostics

Use `/whclient integrations` to see the renderer, local mod detection, shader pack
status and current light counts. The terrain line identifies the controlling setting,
reports the Sodium version when present and shows how many sections White Hour checked
and skipped in the last completed terrain pass. It also explains when the filter is
inactive or transparent surfaces need the entire background.
Radar activity means Xaero actually called the
filter this session. With radar disabled or no entities around, it may never run.
Use `/whclient stats` to check illusion totals and skipped events by cause.
The average interval counts exposed game time between played cues. Both commands
work locally without operator permissions. Counters reset on disconnect.

## Operator checks

During a wave, `/whitehour pattern` accepts `normal`, `low`, `windy`, `still` or `deep`
with an optional wind seed from 0 to 65535. Use `/whitehour status` to read both.

Try these commands in a disposable world. A test cue requires exposed ground during a dense wave.
Walking figures can follow slopes, slabs and stairs. The invisible passerby needs
level ground for its trail. Use `/whitehour integrations` for the server settings.
Extending a dense wave with `/whitehour time` preserves its current buildup.
`/tick freeze` pauses the wave, charging and disorientation. `/tick step` advances them
with the world.

```text
/whitehour status
/whitehour start
/whitehour phase whiteout
/whitehour pattern windy 0
/whitehour time 600
/whitehour debug
/whitehour inspect
/whitehour inspect 12 70 15
/whitehour exposure @s 80
/whitehour event @s crossing
/whitehour event @s passerby
/whitehour event @s footsteps
/whitehour event @s memory
/whitehour event @s rockfall
/whitehour event @s wisp
/whitehour integrations
/whitehour stop
/whitehour reload
```

Use `/whitehour event` on an exposed player during a whiteout. The command explains
why a target is ineligible. A successful request still depends on local conditions for
playback.

To test the echo, walk over two surfaces and request `footsteps` as you stop.
With fewer than three recent steps, the same command plays a generic sequence.
For `memory`, open and close a gate, wait at least ten seconds, then request the
event on open ground. It stays silent if there is no suitable sequence or location.
Try `rockfall` near exposed stone and `wisp` on a clear road. Operator requests
bypass the random draw and do not spend the wave's chance.
Try `watcher` near trees, `waiting` by a sign or door, or `pair`, `companion` and
`departing` on a road. For `latecomer`, turn around after requesting the event.
Use `bell` to hear a false chime. Use `/whitehour phase retreat` and then
`/whitehour time 1` to see the last wisps. The stop command clears them immediately.

## Development

Use JDK 25. Run `./gradlew build` for the JARs and unit tests, or `./gradlew runClient`
for a development client. After accepting the [Minecraft EULA](https://aka.ms/MinecraftEULA),
run `MINECRAFT_EULA=true python3 scripts/smoke.py` to boot the packaged mod twice in a temporary
Fabric world and check structure templates, shelter, lanterns and saved state.

For a quick check of the comparison report scripts, run this from the repository root
with Python 3.11+ and Pillow 10.1+ built with FreeType:

```sh
python3 -m unittest discover -s scripts
```

The tests generate their own inputs and mock GitHub calls. They do not need Java,
Minecraft assets, Vulkan or Minecraft EULA acceptance.

## Comparing a change

Each PR runs a clean client and loopback server twice on one runner, first at the base SHA,
then at the PR head. A separate capture mod pins wind time, light flicker, camera and
poses. It is absent from both release JARs. Each of the 22 scenes gets a warm-up,
100 consecutive frame intervals and a screenshot. The first four show the main menu,
White Hour settings, a view over the fog and a roadside apparition. Older versions
without settings show the Mod Menu list in that scene. A second frame below
the apparition shows the wandering light, or the empty road in older builds.

Both runs install the same Jade build on client and server. After the encounter the
camera looks at a Mist Gauge and a ready Ward Lantern in turn. Capture waits for Jade
to draw the correct block name and all three readings. A baseline without the integration
shows Jade's standard block tooltip. The report enlarges the tooltip area for readability
and counts changed pixels across the full frame.

First-person views pair the lantern with the gauge and clock. An extra untimed
frame shows the offhand gauge reading before the hands swap. Nine more untimed
views cover the clock countdown, an offhand clock beside a left-aligned Jade
tooltip, a warning during a clock reading, a standalone
warning, both placed instruments with the Jade overlay hidden, and the inventory
tooltips for all three items. Both comparison clients explicitly enable the
clock and lantern readings. The capture mod uses the server's inspection replies
and phase changes, samples fixed countdown values, and opens a client-only chest
for the tooltips. These views count toward the pixel differences on their parent
sheets. They are also available as individual PNGs.
The front view shows two lanterns. The three-quarter view pairs
a lantern with the gauge.

The unseen passerby is held mid-stride. Earlier versions show the same empty road.
For the sound-only echo, the capture mod simulates four steps from planks to gravel
and records the sounds each version queues in `echo-trace.json`. The report plots
their timing and materials below the screenshot. The chart stays outside the game
and the pixel comparison.

Ten outdoor and shelter comparisons cover a night bridge, lanterns on a forest road,
a ward boundary, a closed house, the same room after the door grace period, a second
player carrying a lantern, the Y 95/96 boundary, water, the change from warning to
whiteout and the wind at one-second intervals. The ward shot pairs an empty hand
with the same view holding a Mist Gauge. The second player raises a lantern, then
a placed ward restores their name. Walker joins as a real client and skips world
rendering once loaded. The observing client still renders the entire scene.
Extra views wait for the relevant client state, including the light update or
terrain refresh. Timed scenes keep their full warm-up and sample count.
The waterfront comparison pairs open water with
a daytime view under a cliff during the warning, when low mist is strongest.
Only the first view in each stack contributes timings.

After those 41 captures, the harness samples 14 routes at six stops each, including
a boat under a bridge, an approaching bank, door and window views and an uphill
encounter. At noon it tilts from a snowy clearing to the sky and climbs from
Y 96 to Y 128 to show the top of the bank against the horizon.
The capture mod moves the camera independently of the player along the cliff,
shore turn, dew, tree line, windows, snow and uphill encounter routes. Each
stop checks the rendered view and clock before saving. The warning sequence
keeps one observer while the server advances the phase. Ward, shelter, boat
and altitude checks still move the player at every stop. The boat shots wait for
the rider and hull to settle on the water. For the boat and hearth shots the capture
mod replays particle emissions with fixed seeds and ages.
A tree line comes into view beneath a tower as the camera approaches from
74 blocks away. A separate six-frame dive crosses the crest twice in consecutive
renders to catch stale terrain lists. A continuous road shot adds 61 frames with the wind frozen. The
camera moves four blocks forward, four sideways and turns 30 degrees. Play it
at 20 fps in the report or compare seven checkpoints in the PR. Each revision
contributes 192 frames before the discovery gallery. The strips show both
revisions and the pixel difference. Play or scrub each sequence in the HTML report.
The brightness jump measures the change in mean luminance between stops. Motion
mismatch counts pixels where the signed luminance difference between revisions
changes by at least 24 out of 255. Camera motion can raise either value. These
samples help locate visual changes and do not enter the performance measurements.

Starting with alpha.23, another 15 untimed frames show the five workshop variants,
the workshop interior, four other structures, the finds in hand and in a chest,
and three tooltips. The camera visits the structures with the player at one fixed
position. The client uses a drawing and waits for the matching tablet to show the
learned recipe. The report shows the new frames on their own when the base predates
discovery. When both versions support them, it counts pixel changes separately.

The PR comment links the comparison or embeds the images. The Actions artifact contains
`report/index.html`, original PNGs and frame samples. CI uses Mesa software Vulkan at
960×540, which exercises the standard shaders. Treat the median and p95 deltas as
a regression signal on that runner. They include the game loop and frame presentation.
On hardware, check the client log for `White Hour whiteout shaders ready` before
measuring the faster path with shader packs off.

In each `metrics.json`, `renderMs` records wall time inside `GameRenderer.render`.
The two values in `terrain` count candidate and skipped sections at the final pose.
The vanilla list can include empty sections. Sodium counts entries with geometry.
Older versions without counters return an empty array.

For a separate hardware run, add `--gpu-timing` to the benchmark command below.
Vulkan timestamps bracket the renderer (`frameGpuMs`) and White Hour's fog pass
(`fogGpuMs`, including uploads and compositing). The last eight
pairs and any unavailable results are omitted to avoid blocking the GPU. Use more
than eight frames. Scenes without a fog pass have an empty `fogGpuMs` list. These measurements
do not represent total frame time or time spent on the CPU.

To repeat on a Vulkan desktop with Java 25, Python 3 and Pillow 10.1+, build the base
JAR in a separate clean checkout. Keep that checkout at the commit used to build
the JAR, then run these commands from the head checkout after accepting the Minecraft EULA.

```sh
./gradlew prepareComparison downloadAssets
MINECRAFT_EULA=true python3 scripts/benchmark.py /path/to/base.jar --width 1920 --frames 2000
BASE_SHA="$(git -C /path/to/base-checkout rev-parse HEAD)" HEAD_SHA="$(git rev-parse HEAD)" python3 scripts/report.py build/comparison
```

## Releases

Update `version` in `gradle.properties` and open a PR to `main` from a branch such as
`release/0.1.0-alpha.2` for `0.1.0-alpha.2+26.4`. CI checks the branch name and packages
the JAR and sources for review. Merging a release PR from this repository triggers fresh
validation of the merge commit. Only that commit can receive its version tag and GitHub
release with both JARs, `release.json` and `SHA512SUMS`. Alpha and beta versions publish
as prereleases. Ordinary PRs, closed unmerged PRs and direct tag pushes cannot publish.

The tag suffix and `minecraft` in `release.json` identify the build target.
`minecraft_range` mirrors the Fabric dependency in the JAR. For older releases
without this field, use the exact game version.

## License

MIT. This independent project is not affiliated with Mojang or Microsoft.
