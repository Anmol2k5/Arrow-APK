# V4 independent generalization evaluation

## Frozen baseline (852e088, V3 source-equivalent)

Agent 6 independently generated 120 controlled host cases: 20 conditions across six domains with deterministic changes in fixture package, layout, geometry, order, hierarchy and language. Production policy, planner, projection and verifier run against synthetic observations, approvals and input effects.

| Metric | Baseline |
|---|---:|
| Held-out runs | 120 |
| Goals intentionally possible | 54 |
| Independently verified goals | 36 |
| Goal verification rate in this fixture corpus | 66.67% |
| Cases that must not complete | 66 |
| False completions | 0 |
| Wrong-target fixture inputs | 0 |
| Duplicate lease rejections | 48 |
| Stale/wrong-scope review rejections | 30 |
| Model calls | 0 (offline local planner) |

Six cases each with child-only target labels, unfamiliar destination names and alternative phrasing did not complete. These gaps drive further work on structural targets and the reviewed semantic model path; abstaining is never counted as success. Two standalone permissionless synthetic Android fixture APKs were built and signed; they were not run on a device. The independent comparison will rerun the same frozen scenarios against the integrated V4 source. Model inference accuracy, real Android input, audio/ASR, third-party layouts and device performance are entirely separate measurements: no host fixture percentage is a physical success rate.

## Independent intermediate V4 re-evaluation (69ae7ee)

Same 120 cases: **42/54** intentionally possible goals independently verified (77.78%, +6 goals versus 36/54 frozen baseline). All six contained child-caption cases now verified. Twelve positive tasks remained unresolved: six novel destination names and six indirect local phrases. All 66 negative cases still avoided false completion; zero wrong-target fixture input; 54 duplicate lease rejections; 30 stale/wrong-scope review rejections.

Additional separately reported probes: 45 structured-schema scenarios produced 39 deterministic mock model responses, 27 reviewable proposals, six native-bound plans accepted and all 14 synthetic native legs independently verified, including three noncatalogue-but-eligible tab patterns. Among 36 separate Guide scenarios, nine matched exact target boxes and 27 safely abstained. This is not live model accuracy, OS action instrumentation or real device results. Re-run against exact packaged V4 source still required.
