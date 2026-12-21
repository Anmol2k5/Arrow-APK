# Arrow Android assistant continuation

Verified source baseline: d605fcec4624e103f993c2a4541cc42b3e6549c3.

| Area | This change | Still missing or unverified |
| --- | --- | --- |
| Accounts and models | Settings explains guest, relay and Nano access. | Live Arrow signup, Google/email accounts, account backend and approved ChatGPT Android authentication. |
| Phone planning | Launch review is single-use; new English, Hindi and Hinglish scroll phrasing creates inert drafts. | Learned shortcuts and broader third-party app testing; no unrestricted unattended app control. |
| Vision | Changes of scope and stale OCR callbacks discard results; one visual request stays in flight until OCR finishes. | Additional recognition classes, held-out accuracy and physical-device testing. |
| Voice | Exact “Stop everything” ends the bounded session without contacting the provider. | Bluetooth, on-device microphone and wake reliability. |
| Dynamic Island | Level changes do not reorder producers or extend terminal cards. Stale controls are checked before dispatch. | Physical-device overlay and TalkBack verification. |
| Local memory | Added explicit preference categories and clear abandoned drafts. | Account sync, automatic learning and new drawing or teaching functions. |

See [phone-agent-acceptance.md](phone-agent-acceptance.md) for the baseline
feature boundaries and device checklist.
