# Android assistant reference audit

No new third-party code, assets, model weights or privileged runtime are bundled.

| Reference | Audited revision | License | Relevant design |
| --- | --- | --- | --- |
| [Freedive](https://github.com/LarryWg/freedive) | 5eb6c7730e2d2f37c747ce27b9c1dc9cf32da945 | MIT | Session separates preview from confirmation. Arrow retains its own planner and action policy. |
| [TryWani](https://github.com/TryWani/trywani) | 869954415fd3d31db2bab8026edc5b2ef8bde6b2 | MIT | VoiceIsland separates UI state from microphone metering. |
| [Joyride](https://github.com/fundotinc/joyride) | a4afc71f01ec98d5f09ac5f3c7927a62e9ee77b6 | MIT | Overlay, pointer and ink components separate drawing from screen acquisition. Its runtime is not bundled. |
| [HeyTappy](https://github.com/adityapeela/heytappy) | c94c1f384756d7165164a498993deafe499bfbd3 | No license found in the audited tree | Guide annotation lifecycle inspected as a design reference only. |

A source license does not establish hosted-service eligibility. See
[model-account-readiness.md](model-account-readiness.md).
