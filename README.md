# APCutscene — "The Purge Warden" + "The Battle Above the Purge"

A 45-second in-game cinematic for Paper 26.3. Type `/start` and watch:
a squad of AP troopers trapped at a jammed blast door, the lights die, a crimson
blade ignites in the dark, and the Purge Warden walks through them.

No NPC plugin needed — the actors are animated armor stands, the blade/bolts are
display entities, the camera is a smooth spectator rig. Everything is built in its
own void world (`apcutscene`), so your main world is never touched.

## Commands
- `/start` — play the corridor cutscene (permission `apcutscene.start`, default: op)
- `/start2` — play the space battle (needs the resource pack): original capital ships and fighters
  over a night-side city planet, an original soundtrack, and *you* in the cockpit of the lead fighter
- `/start stop` or `/start2 stop` — skip it
- `/start reload` — reload config.yml (`apcutscene.admin`)

## Build (GitHub)
Push this folder to a GitHub repo. The workflow in `.github/workflows/build.yml`
builds with Java 25 and uploads an artifact called **APCutscene** containing:
- `APCutscene-1.0.0.jar` → put in `plugins/`
- `apcutscene-pack.zip` → the resource pack (its SHA-1 is printed in the build log)

## Resource pack (recommended)
1. Upload `apcutscene-pack.zip` to a host with a direct download link (e.g. minepack.fr).
2. Put the link and SHA-1 into `plugins/APCutscene/config.yml`.
3. `/start reload`, then `/start`.

Without the pack it still plays, with vanilla netherite/leather armor and crossbows
and no cinematic overlays.
