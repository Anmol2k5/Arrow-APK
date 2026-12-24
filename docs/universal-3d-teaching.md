# Local, editable 3D teaching
These bundled, offline scenes have independent, named mesh components. They are not just
images. No captions or screenshots need to be sent to a service to use them. An unknown
subject is not silently mapped to a different lesson.

|Subject|What the visual actually shows|
|---|---|
|Passenger aeroplane|Fuselage, glazing, swept/tapered wings, undercarriage, twin nacelles and fan groups|
|Civil turbofan|Cutaway, fan, compressor, combustion region, turbine, shaft and two airflow tracers|
|Electrical transformer|Separate windings, laminated core, flux indicator and two sampled AC voltage traces on a shared scale|
|AI transformer|Tokens, Q/K/V, three-by-three scaled dot-product attention weights, output and residual path|
|Solar system|Eight editable planets on separate orbit pivots, their paths, and a ringed Saturn|
|Four-stroke engine|Four valve phases and a constant-length connecting rod constrained to a crank and translating cylinder piston|
|Human heart|Four chambers, main vessels and valves, cutaway and an illustrative blood-flow marker through the two circuits|
|Brushed DC motor|Magnets, field arrows, rotating armature, coil, commutator, brushes and shaft|
|Mathematics and science|Parabola with tangent, wave phase on a frozen snapshot, small-angle pendulum, refracted rays via Snell’s law, vector addition, cubic lattice, tetrahedral methane, saddle-surface mesh grid|

All 16 scenes have English/Hindi caption pairs, camera-focus target IDs and at most 96 components.
The eight showcase lessons add progressive captions, simpler restatements, examples and formulas.
Turn/voltage commands on the transformer recompute its ratio, graph amplitudes and caption.
For example, “set secondary turns to 16” on the default 8-turn primary with 12 V input
gives 24 V AC output. “Set lesson level to engineering” adds the worked example and formula.
Changed decorations, paint and visibility survive parameter changes; missing/re-shaped required components
are never replaced without telling the user. The strict command grammar does not interpret arbitrary code.
A user-authored caption is not silently replaced when changing narrative language.

**Limits.** These are schematic models, not CAD, CFD, a medical simulator or photorealistic assets. A
winding's rendered helix is illustrative, not a turn count. Orbital periods and distances are compressed
for visibility. The heart shows sequence, not simulated haemodynamics. Exporting static meshes
does not imply an interoperable export contains every procedural per-frame illustration. Title inference
uses only an explicitly authorized, current, non-secure supported player title. This does not analyze video frames,
subtitles, unrelated app content or physical phone audio.

**Reproduction.** On Node 24 run `node --test tests/universal-lessons.test.mjs` from `mobile`. For
native kinematics use `scripts/ci/test-universal-native.sh`; tests resolve a fixed-length crank/rod/wrist
at 1,305 sampled poses and cover valve timing, both flow tracers, the pendulum period, and AC phase.
From the repository root run `qa/universal-lessons/make-preview.sh /path/to/locked-android-json.jar output.png`
to generate a 16-scene contact sheet with **production software rendering** on the JVM. The script checks
the test dependency SHA before use. Host images are not Android screenshots or a performance benchmark.

These geometric assemblies, lesson text and deterministic motions are original work. The OpenClicky
stage/player was inspected as an architectural reference, not copied. Educational concept references:
[NASA planets](https://science.nasa.gov/solar-system/planets/),
[NHLBI blood flow](https://www.nhlbi.nih.gov/health/heart/blood-flow), and
[Vaswani et al. on attention](https://arxiv.org/abs/1706.03762).
