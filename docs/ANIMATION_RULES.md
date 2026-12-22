# Animation rules

Set by the owner on 22 December 2026. Permanent, for all GTACTV animation work, by every agent, in every chat.

## Sources, in this order

1. Mixamo (highest quality that fits).
2. ActorCore, only for what Mixamo lacks.
3. Video-to-motion-capture from the owner's reference clips.
4. Hand animation in Blender.

Never create accounts, buy anything or ask for the owner's passwords. If a download needs their login, give them an exact list: clip name, site, settings. Meanwhile keep working on the rest.

Never commit raw Mixamo or ActorCore files to a public repo: only the converted data the game needs.

Note each clip's source and licence in [ANIMATION_CREDITS.md](ANIMATION_CREDITS.md).

## How to animate

- Before posing, find real reference of the action and write down key poses and timing. If you can't find or view any, ask the owner to film it.
- Use IK for hands and feet. Hands stay locked to the wheel, oar, ropes, stretcher handles and packages.
- Block key poses first, then breakdowns, then curves.
- Real body mechanics: weight shifts before movement, hips lead, limbs move in arcs with slight delays, ease in and out. Heavy objects look heavy.
- Smooth transitions into and out of idle. Loops have no visible jump.
- Fit every clip to our actual characters and boats, never just import it and call it done.

## Quality check, every animation

- Render contact sheets and a short clip from front, side and 3/4, and inspect them.
- Then test in the game, including first-person view: the camera must not be blocked.
- Fail if there is: foot sliding, clipping, floating hands or objects, snapping joints, twisted wrists, robotic constant speed, popping between clips.
- Fix and re-render until it passes. Never call something done if you haven't seen it moving.

## Performance

Optimise bones and keyframes, don't update off-screen or distant characters every frame, and don't lower the current frame rate.

## Report

For each animation: source, what you changed, clips or images proving it works, and anything still weak, stated honestly. Don't wait for the owner's approval to continue.
